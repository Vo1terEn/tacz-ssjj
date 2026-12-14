local default = require("tacz_default_state_machine")

local function copy(value, seen)
    if type(value) ~= "table" then return value end
    seen = seen or {}
    if seen[value] then return seen[value] end
    local result = {}
    seen[value] = result
    for key, item in pairs(value) do result[copy(key, seen)] = copy(item, seen) end
    return setmetatable(result, getmetatable(value))
end

local machine = copy(default)

-- There is no aim pose or shell ejection animation for this weapon.
function machine.ADS_states.normal.update(this, context)
end

local idle_transition = machine.main_track_states.idle.transition
function machine.main_track_states.idle.transition(this, context, input)
    if input == INPUT_SHOOT then return this.main_track_states.idle end
    return idle_transition(this, context, input)
end

function machine.gun_kick_state.transition(this, context, input)
    if input == INPUT_SHOOT then
        local track = context:getAsSingletonTrack(this.GUN_KICK_TRACK_LINE)
        context:runAnimation("shoot", track, true, PLAY_ONCE_STOP, 0)
    end
    return nil
end

-- The server sends this input only after spawning a beacon. Keep the default main
-- track available for draw, reload and inspection.
machine.shield_beacon_state = {}
function machine.shield_beacon_state.transition(this, context, input)
    if input == "shield_beacon_launch" then
        local trackIndex = this.PARALLEL_TRACK_1 or this.MAIN_TRACK
        local track = context:getTrack(this.STATIC_TRACK_LINE, trackIndex)
        context:runAnimation("shield_beacon_launch", track, false, PLAY_ONCE_STOP, 0.04)
    elseif this.PARALLEL_TRACK_1 and (input == INPUT_PUT_AWAY or input == INPUT_RELOAD or input == INPUT_INSPECT) then
        context:stopAnimation(context:getTrack(this.STATIC_TRACK_LINE, this.PARALLEL_TRACK_1))
    end
    return nil
end

local default_states = machine.states
function machine:states()
    local states = default_states(self)
    table.insert(states, self.shield_beacon_state)
    return states
end

return machine
