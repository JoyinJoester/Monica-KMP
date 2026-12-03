package com.monicapass.kmp.ui.components

import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultEntry

/** Resolve renamed categories before falling back to the legacy text stored on an entry. */
internal fun VaultEntry.categoryDisplayName(categories: List<VaultCategory>): String? =
    categories.firstOrNull { it.id == categoryId }?.name?.takeIf { it.isNotBlank() }
        ?: category.takeUnless { it.isBlank() || it == "未分类" }
