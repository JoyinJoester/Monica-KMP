local trimmed <const> = input:gsub("^%s+", ""):reverse():gsub("^%s+", ""):reverse()
return trimmed
