#version 150
uniform sampler2D Sampler0;
uniform sampler2D Sampler2;
in vec2 baseUV;
in vec2 lightUV;
flat in float mode;
out vec4 fragColor;
uniform vec4 SsjjPhotonClip;
uniform vec4 SsjjPhotonOutput;
void surface() {
    vec4 base = texture(Sampler0, baseUV);
    if (mode < 0.1) {
        fragColor = vec4(base.rgb, 1.0);
        return;
    }
    if (base.a < 0.36) discard;
    vec4 atlas = texture(Sampler2, lightUV);
    vec3 rgbm = atlas.rgb * (atlas.a * 8.0);
    vec3 light = mode < 0.8 ? vec3(lightUV.x) : clamp(0.18 + rgbm * 1.09, 0.28, 2.8);
    fragColor = vec4(base.rgb * light, 1.0);
}
void main() {
    if (SsjjPhotonOutput.x < 0.0) discard;
    surface();
    if (SsjjPhotonOutput.x > 0.0) {
        if (any(greaterThan(gl_FragCoord.xy, SsjjPhotonOutput.zw * SsjjPhotonClip.z))) discard;
        vec3 c = max(fragColor.rgb, vec3(0.0));
        vec3 linear = c * (c * (c * 0.305306011 + 0.682171111) + 0.012522878);
        vec3 working = mat3(0.627404, 0.069097, 0.016391,
                            0.329283, 0.919540, 0.088013,
                            0.043313, 0.011362, 0.895595) * linear;
        float alpha = clamp(fragColor.a, 0.0, 1.0);
        fragColor = vec4(working * alpha, alpha * SsjjPhotonOutput.y);
    }
}
