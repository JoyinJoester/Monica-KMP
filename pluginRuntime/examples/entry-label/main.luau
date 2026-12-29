local values = require("@monica/sdk").values
local title = values["entry.title"]
local host = values["entry.host"]
local label = title
if host ~= "" then
    if values.order == "主机名在前" then
        label = host .. " · " .. title
    else
        label = title .. " · " .. host
    end
end
return string.format("%02d. %s", values.number, label)
