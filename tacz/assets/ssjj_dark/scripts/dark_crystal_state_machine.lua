-- The blade has no firearm fire/reload/ADS state. Server acknowledgements own attacks.
local pose = {}
local moving = setmetatable({}, {__mode="k"})
function pose.entry(self, context)
    context:runAnimation("static_idle", context:getTrack(0, 0), false, LOOP, 0)
end
function pose.transition(self, context, input)
    if input == "dark_light" or input == "dark_light_alt" or input == "dark_heavy" then
        -- Reuse one action runner; a rapid combo replaces its preceding recovery.
        context:stopAnimation(context:getTrack(0, 1))
        context:runAnimation(input, context:getTrack(0, 1), false, PLAY_ONCE_STOP, 0.025)
    elseif input == "dark_walk" and not moving[context] then
        moving[context] = true
        context:runAnimation("walk", context:getTrack(0, 0), false, LOOP, 0.1)
    elseif input == "dark_idle" and moving[context] then
        moving[context] = false
        context:runAnimation("static_idle", context:getTrack(0, 0), false, LOOP, 0.1)
    elseif input == INPUT_INSPECT then
        context:runAnimation("inspect", context:getTrack(0, 1), false, PLAY_ONCE_STOP, 0.08)
    end
end
local machine = {}
function machine:initialize(context)
    moving[context] = false
    context:ensureTrackLineSize(1)
    context:ensureTracksAmount(0, 2)
    context:runAnimation("draw", context:getTrack(0, 1), false, PLAY_ONCE_STOP, 0.05)
end
function machine:states() return {pose} end
function machine:exit(context)
    moving[context] = nil
    context:stopAnimation(context:getTrack(0, 0))
    context:stopAnimation(context:getTrack(0, 1))
end
return machine
