#version 150
uniform sampler2D Sampler0;
uniform sampler2D Sampler3;
uniform vec4 DepthUV;
uniform vec4 WavePass;
in vec4 tint;
in vec2 uv;
in float distanceToView;
out vec4 fragColor;
void main() {
    vec4 color = texture(Sampler0, uv) * tint;
    float intensity = max(max(color.r, color.g), color.b) * color.a;
    if (WavePass.x < 0.0) {
        // Fog depth only where the effect actually contributes. Leave transparent padding alone.
        if (intensity < 0.035 || any(greaterThanEqual(gl_FragCoord.xy, WavePass.yz * DepthUV.z))) discard;
        fragColor = vec4(0.0);
        gl_FragDepth = gl_FragCoord.z;
        return;
    }
    if (intensity < 0.001) discard;
    vec2 worldUV = (gl_FragCoord.xy / vec2(textureSize(Sampler3, 0))) * DepthUV.z + 0.5 * DepthUV.xy;
    float scene = texture(Sampler3, worldUV).r;
    if (gl_FragCoord.z > scene + 0.000002) discard;
    float fade = 1.0 - smoothstep(WavePass.y, max(WavePass.z, WavePass.y + 0.01), distanceToView);
    // A fallback originating at the eye must not turn the near plane into a solid flash.
    if (WavePass.x == 0.0) fade *= smoothstep(0.45, 1.05, distanceToView);
    fragColor = vec4(color.rgb, color.a * fade);
    // The model is drawn into a fresh, compressed depth range. Its depth is independent of the scene.
    gl_FragDepth = WavePass.w > 0.5 ? 1.0 : gl_FragCoord.z;
}
