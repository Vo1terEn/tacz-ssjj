#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec4 vertexColor;
out vec2 texCoord;
uniform mat4 JudgmentWorld;
out vec3 judgmentView;
out vec2 judgmentZW;
void ssjjSourceMain() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    judgmentView = view.xyz;
    judgmentZW = (JudgmentWorld * view).zw;
    vertexColor = Color;
    texCoord = UV0;
}

uniform vec4 SsjjPhotonClip;

void main() {
    ssjjSourceMain();
    if (SsjjPhotonClip.w == 0.0) return;
    float scale = SsjjPhotonClip.z;
    gl_Position.xy = gl_Position.xy * scale
        + gl_Position.w * (vec2(scale - 1.0) + SsjjPhotonClip.xy);
}
