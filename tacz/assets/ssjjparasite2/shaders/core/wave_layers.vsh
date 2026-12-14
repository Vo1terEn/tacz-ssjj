#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 DepthUV;
uniform vec4 WavePass;
out vec4 tint;
out vec2 uv;
out float distanceToView;
void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    if (WavePass.x < 0.0) {
        gl_Position.xy = gl_Position.xy * DepthUV.z + gl_Position.w * (vec2(DepthUV.z - 1.0) + DepthUV.xy);
    }
    distanceToView = length(view.xyz);
    tint = Color;
    uv = UV0;
}
