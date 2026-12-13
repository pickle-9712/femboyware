#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in vec2 Local;
layout(location = 4) in vec4 Shape;
layout(location = 5) in vec4 Extra;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec2 vUv;
layout(location = 2) out vec2 vLocal;
layout(location = 3) flat out vec4 vShape;
layout(location = 4) flat out vec4 vExtra;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vColor = Color * ColorModulator;
    vUv = UV0;
    vLocal = Local;
    vShape = Shape;
    vExtra = Extra;
}
