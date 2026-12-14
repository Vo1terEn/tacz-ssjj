-- Deep-copy TaCZ's native states so these changes are local to this gun family.
local default = require("tacz_default_state_machine")
local function clone(value, seen)
    if type(value) ~= "table" then return value end
    seen = seen or {}
    if seen[value] then return seen[value] end
    local result = {}
    seen[value] = result
    for key, item in pairs(value) do result[clone(key, seen)] = clone(item, seen) end
    return setmetatable(result, getmetatable(value))
end
local M = clone(default)
-- The source has no dedicated ADS start/end clip; native iron sight positioning is used.
function M.ADS_states.normal.update(this, context)
end
-- Source attack already contains the revolver's own motion; no casing fallback is used.
local default_main_transition = M.main_track_states.idle.transition
function M.main_track_states.idle.transition(this, context, input)
    if input == INPUT_SHOOT then return this.main_track_states.idle end
    if input == INPUT_BAYONET_STOCK then
        context:runAnimation("melee_bash", context:getTrack(this.STATIC_TRACK_LINE, this.MAIN_TRACK), false, PLAY_ONCE_STOP, 0.05)
        return this.main_track_states.idle
    end
    return default_main_transition(this, context, input)
end
function M.gun_kick_state.transition(this, context, input)
    if input == INPUT_SHOOT then
        local track = context:getAsSingletonTrack(this.GUN_KICK_TRACK_LINE)
        context:runAnimation("shoot", track, true, PLAY_ONCE_STOP, 0)
    end
    return nil
end
return M
