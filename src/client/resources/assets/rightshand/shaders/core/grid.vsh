#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// The vertex format of entities with another meaning, see GridOverlay.java
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

layout(location = 0) out vec3 fromEye;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out vec2 place;
layout(location = 3) flat out ivec2 size;
layout(location = 4) flat out ivec2 start;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    // The normal is always 0, but every input has to be used
    fromEye = Position + Normal * 0.0;
    vertexColor = Color;
    place = UV0;
    size = UV1;
    start = UV2;
}
