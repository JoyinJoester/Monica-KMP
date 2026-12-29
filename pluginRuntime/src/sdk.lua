local command, output
local sdk = { input = input, values = values, commands = {}, ui = {} }
function sdk.commands.register(spec)
    assert(command == nil and type(spec.execute) == "function")
    command = spec.execute
end
function sdk.ui.toast(text)
    assert(type(text) == "string")
    output = text
end
function require(name)
    assert(name == "@monica/sdk")
    return sdk
end
return function(result)
    if command then
        if sdk.values then result = command(input, sdk.values)
        else result = command(input) end
    end
    if result == nil then return output end
    return result
end
