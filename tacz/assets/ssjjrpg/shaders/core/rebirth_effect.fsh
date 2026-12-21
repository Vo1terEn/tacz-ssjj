#version 150
uniform sampler2D Sampler0;
in vec4 shade;
in vec2 baseUV;
out vec4 fragColor;
uniform vec4 SsjjPhotonClip;
uniform vec4 SsjjPhotonOutput;
void main() {
    if (SsjjPhotonOutput.x < 0.0) discard;
    fragColor = texture(Sampler0, baseUV) * shade;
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
