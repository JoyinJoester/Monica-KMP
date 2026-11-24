package com.monicapass.kmp.domain

        fun generateMonicaSimilarPassword(
            passwords: List<VaultEntry>,
            targetLength: Int,
            includeUppercase: Boolean,
            includeLowercase: Boolean,
            includeNumbers: Boolean,
            includeSymbols: Boolean,
            allowedSymbols: String? = null,
            excludeSimilar: Boolean,
            excludeAmbiguous: Boolean,
            weightPercent: Int,
            randomBytes: (Int) -> ByteArray,
        ): String {
            fun generateBasePassword(length: Int, includeUppercase: Boolean, includeLowercase: Boolean,
                includeNumbers: Boolean, includeSymbols: Boolean, allowedSymbols: String?,
                excludeSimilar: Boolean, excludeAmbiguous: Boolean): String = generateSecurePassword(
                    PasswordGeneratorPolicy(length = length, includeUppercase = includeUppercase,
                        includeLowercase = includeLowercase, includeDigits = includeNumbers,
                        includeSymbols = includeSymbols, customSymbols = allowedSymbols.orEmpty(),
                        excludeSimilar = excludeSimilar, excludeAmbiguous = excludeAmbiguous,
                        uppercaseMin = 0, lowercaseMin = 0, digitsMin = 0, symbolsMin = 0), randomBytes)
            if (passwords.isEmpty()) {
                return generateBasePassword(
                    length = targetLength,
                    includeUppercase = includeUppercase,
                    includeLowercase = includeLowercase,
                    includeNumbers = includeNumbers,
                    includeSymbols = includeSymbols,
                    allowedSymbols = allowedSymbols,
                    excludeSimilar = excludeSimilar,
                    excludeAmbiguous = excludeAmbiguous
                )
            }

            val weight = weightPercent.coerceIn(0, 100) / 100f // 0..1

            // 1) 目标长度：根据用户长度滑条与历史平均长度混合
            val avgLength = passwords.map { it.password.length }
                .average()
                .toInt()
                .coerceIn(4, 128)
            val mixedLength = ((targetLength * (1 - weight)) + (avgLength * weight)).toInt().coerceIn(4, 128)

            // 2) 字符集：尊重用户复选框，历史仅作参考
            val historyUse = analyzeCharUsage(passwords)
            val finalIncludeUpper = includeUppercase && historyUse.useUpper
            val finalIncludeLower = includeLowercase && historyUse.useLower
            val finalIncludeNumber = includeNumbers && historyUse.useNumber
            val finalIncludeSymbol = includeSymbols && historyUse.useSymbol

            // 若全部被禁用，则回退为用户勾选的原始值（避免全 false）
            val safeUpper = finalIncludeUpper || includeUppercase
            val safeLower = finalIncludeLower || includeLowercase
            val safeNumber = finalIncludeNumber || includeNumbers
            val safeSymbol = finalIncludeSymbol || includeSymbols
            val hasAny = safeUpper || safeLower || safeNumber || safeSymbol

            val commonFragment = findCommonFragment(passwords)

            // fragment 概率受权重影响：权重越高越倾向嵌入
            val shouldEmbed = !commonFragment.isNullOrEmpty() && (secureWordIndex(1_000_000, randomBytes) / 1_000_000f) <= weight

            // 基础长度预留 fragment 空间
            val reserved = if (shouldEmbed) commonFragment!!.length else 0
            val baseLength = (mixedLength - reserved).coerceAtLeast(3)

            val base = generateBasePassword(
                length = baseLength,
                includeUppercase = if (hasAny) safeUpper else true,
                includeLowercase = if (hasAny) safeLower else true,
                includeNumbers = if (hasAny) safeNumber else true,
                includeSymbols = if (hasAny) safeSymbol else true,
                allowedSymbols = allowedSymbols,
                excludeSimilar = excludeSimilar,
                excludeAmbiguous = excludeAmbiguous
            )

            if (!shouldEmbed) return base

            val placement = secureWordIndex(3, randomBytes) // 0 start, 1 middle, 2 end
            val builder = StringBuilder()
            when (placement) {
                0 -> builder.append(commonFragment).append(base)
                1 -> {
                    val split = base.length / 2
                    builder.append(base.substring(0, split))
                    builder.append(commonFragment)
                    builder.append(base.substring(split))
                }
                else -> builder.append(base).append(commonFragment)
            }

            // 补齐长度（若 fragment 占用导致长度不足）
            val remaining = (mixedLength - builder.length).coerceAtLeast(0)
            if (remaining > 0) {
                builder.append(
                    generateBasePassword(
                        length = remaining,
                        includeUppercase = if (hasAny) safeUpper else true,
                        includeLowercase = if (hasAny) safeLower else true,
                        includeNumbers = if (hasAny) safeNumber else true,
                        includeSymbols = if (hasAny) safeSymbol else true,
                        allowedSymbols = allowedSymbols,
                        excludeSimilar = excludeSimilar,
                        excludeAmbiguous = excludeAmbiguous
                    )
                )
            }

            return builder.toString()
        }

        private data class CharUsage(
            val useUpper: Boolean,
            val useLower: Boolean,
            val useNumber: Boolean,
            val useSymbol: Boolean
        )

        private fun analyzeCharUsage(passwords: List<VaultEntry>): CharUsage {
            var useUpper = 0
            var useLower = 0
            var useNumber = 0
            var useSymbol = 0
            val total = passwords.size.toDouble().coerceAtLeast(1.0)

            passwords.forEach { entry ->
                val p = entry.password
                if (p.any { it.isUpperCase() }) useUpper++
                if (p.any { it.isLowerCase() }) useLower++
                if (p.any { it.isDigit() }) useNumber++
                if (p.any { !it.isLetterOrDigit() }) useSymbol++
            }

            return CharUsage(
                useUpper = (useUpper / total) > 0.2,
                useLower = (useLower / total) > 0.2,
                useNumber = (useNumber / total) > 0.2,
                useSymbol = (useSymbol / total) > 0.2
            )
        }

        private fun findCommonFragment(passwords: List<VaultEntry>): String? {
            val freq = mutableMapOf<String, Int>()
            passwords.forEach { entry ->
                val p = entry.password
                if (p.length < 3) return@forEach
                val maxLen = minOf(11, p.length)
                for (len in 3..maxLen) {
                    for (i in 0..p.length - len) {
                        val sub = p.substring(i, i + len)
                        if (sub.isBlank()) continue
                        freq[sub] = freq.getOrDefault(sub, 0) + 1
                    }
                }
            }

            if (freq.isEmpty()) return null

            // Phone-like numeric片段加权，优先出现频率高且长度长的
            return freq.entries
                .maxByOrNull { (key, value) ->
                    val isNumeric = key.all { it.isDigit() }
                    val phoneBoost = if (isNumeric && key.length in 6..11) 1.5 else 1.0
                    (value * key.length * phoneBoost).toInt()
                }
                ?.key
        }
        

