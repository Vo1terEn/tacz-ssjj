#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ProjMat;
out vec2 texUV;
out vec4 vertexColor;
void ssjjSourceMain(){gl_Position=ProjMat*vec4(Position,1);texUV=UV0;vertexColor=Color;}

uniform vec4 SsjjPhotonClip;

void main() {
    ssjjSourceMain();
    if (SsjjPhotonClip.w == 0.0) return;
    float scale = SsjjPhotonClip.z;
    gl_Position.xy = gl_Position.xy * scale
        + gl_Position.w * (vec2(scale - 1.0) + SsjjPhotonClip.xy);
}
