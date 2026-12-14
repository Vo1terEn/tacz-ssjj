#version 150

#moj_import <fog.glsl>

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
in vec4 lightMapColor;
in vec4 overlayColor;
in vec2 texCoord0;
in vec4 normal;

out vec4 fragColor;

void ssjjSourceMain() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a < 0.1) {
        discard;
    }
    color *= vertexColor * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    color *= lightMapColor;
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}

uniform vec4 SsjjPhotonClip;
uniform vec4 SsjjPhotonOutput;

vec3 ssjjWorkingColor(vec3 color) {
    float peak = max(1.0, max(color.r, max(color.g, color.b)));
    vec3 rgb = max(color, vec3(0.0)) / peak;
    vec3 linear = rgb * (rgb * (rgb * 0.305306011 + 0.682171111) + 0.012522878);
    return peak * mat3(0.627404, 0.069097, 0.016391,
                       0.329283, 0.919540, 0.088013,
                       0.043313, 0.011362, 0.895595) * linear;
}

void main() {
    float mode = SsjjPhotonOutput.x;
    if (mode < 0.0) discard;
    ssjjSourceMain();
    if (mode > 0.0) {
        if (any(greaterThan(gl_FragCoord.xy, SsjjPhotonOutput.zw * SsjjPhotonClip.z))) discard;
        float alpha = clamp(fragColor.a, 0.0, 1.0);
        float weight = mode < 1.5 ? alpha : 1.0;
        vec3 radiance = ssjjWorkingColor(fragColor.rgb);
        fragColor = vec4(radiance * weight * max(1.0, SsjjPhotonClip.w), alpha * SsjjPhotonOutput.y);
    }
}
