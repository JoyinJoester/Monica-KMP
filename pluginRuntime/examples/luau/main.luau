local monica = require("@monica/sdk")

monica.commands.register({
    execute = function(text: string): string
        local seen: {[string]: boolean} = {}
        local lines: {string} = {}
        for line in text:gmatch("[^\r\n]+") do
            if not seen[line] then
                seen[line] = true
                table.insert(lines, line)
            end
        end
        return table.concat(lines, "\n")
    end,
})
