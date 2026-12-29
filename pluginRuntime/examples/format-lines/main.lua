local m = require("@monica/sdk")

m.commands.register({
    execute = function(_, values)
        local lines, seen = {}, {}
        for line in values.lines:gmatch("[^\r\n]+") do
            local trimmed = line:match("^%s*(.-)%s*$")
            if trimmed ~= "" and (not values.unique or not seen[trimmed]) then
                lines[#lines + 1] = trimmed
                seen[trimmed] = true
            end
        end
        if values.order == "升序" then
            table.sort(lines)
        elseif values.order == "降序" then
            table.sort(lines, function(a, b) return a > b end)
        end
        return table.concat(lines, "\n")
    end,
})
