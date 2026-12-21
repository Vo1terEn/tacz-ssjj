#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec2 baseUV;
out vec2 lightUV;
flat out float mode;
uniform vec4 SsjjPhotonClip;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    baseUV = UV0;
    lightUV = vec2(UV2) / 32767.0;
    mode = Color.a;
    if (mode < 0.1) gl_Position.z = gl_Position.w;
    if (SsjjPhotonClip.w > 0.0)
        gl_Position.xy = gl_Position.xy * SsjjPhotonClip.z +
            gl_Position.w * (vec2(SsjjPhotonClip.z - 1.0) + SsjjPhotonClip.xy);
}
