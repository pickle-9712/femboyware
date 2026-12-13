#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

uniform sampler2D Sampler2;

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec2 vMaterial;
layout(location = 2) out vec3 vNormal;
layout(location = 3) out vec3 vPosition;
layout(location = 4) out vec4 vLight;
layout(location = 5) out float sphericalVertexDistance;
layout(location = 6) out float cylindricalVertexDistance;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // Position is relative to the camera with world orientation; the camera sits at the origin.
    vPosition = Position;
    vNormal = Normal;
    vColor = Color;
    vMaterial = UV0;
    vLight = sample_lightmap(Sampler2, UV2);
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
}
