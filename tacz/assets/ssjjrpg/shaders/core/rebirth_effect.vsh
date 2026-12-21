#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 SsjjPhotonClip;
out vec4 shade;
out vec2 baseUV;
void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    shade = Color;
    baseUV = UV0;
    if (SsjjPhotonClip.w > 0.0)
        gl_Position.xy = gl_Position.xy * SsjjPhotonClip.z +
            gl_Position.w * (vec2(SsjjPhotonClip.z - 1.0) + SsjjPhotonClip.xy);
}
