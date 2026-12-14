#version 330
#extension GL_ARB_separate_shader_objects : require

// Glass Items: keeps the depth buffer as it is just before the hand draws, packed into a colour
// (24 bits over red, green and blue), so afterwards only what the hand changed counts as the hand.

uniform sampler2D DepthSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

void main() {
    float v = floor(clamp(texture(DepthSampler, texCoord).r, 0.0, 1.0) * 16777215.0);
    fragColor = vec4(floor(v / 65536.0), mod(floor(v / 256.0), 256.0), mod(v, 256.0), 255.0) / 255.0;
}
