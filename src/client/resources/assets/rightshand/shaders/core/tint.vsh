#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// See Corner.java
layout(location = 0) in uvec2 Corner;

layout(location = 0) out vec4 vertexColor;

const uint DENIED = 1u;
const uint OWN = 2u;
const uint DRY = 0u;

float share(float value, float start, float end) {
    return value <= start ? 0.0 : value >= end ? 1.0 : (value - start) / (end - start);
}

vec3 unpackColor(float color) {
    uint rgb = uint(color);
    return vec3(rgb >> 16u & 255u, rgb >> 8u & 255u, rgb & 255u) / 255.0;
}

void main() {
    // The texture matrix carries the settings, see FaceStore.java
    vec3 eyeSection = TextureMat[0].xyz;
    uint layer = uint(TextureMat[0].w);
    vec3 eye = TextureMat[1].xyz;
    uint shown = uint(TextureMat[1].w);
    vec4 fog = TextureMat[3];
    float range = TextureMat[2].w;

    uint kind = (Corner.y >> 12u & 3u) & shown;
    uint cornerLayer = Corner.y >> 14u & 3u;
    if (kind == 0u || cornerLayer != DRY && cornerLayer != layer) {
        // All corners at the same spot, so nothing is drawn
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        vertexColor = vec4(0.0);
        return;
    }

    vec3 inSection = vec3(Corner.x & 4095u, Corner.x >> 12u & 4095u, Corner.y & 4095u) / 128.0 - 8.0;
    ivec3 section = ivec3(Corner.x >> 24u, Corner.y >> 16u & 255u, Corner.y >> 24u);
    // Only the lowest 8 bits are known, the closest section with these bits is the right one
    ivec3 distance = (section - ivec3(eyeSection) + 128 & 255) - 128;
    vec3 position = vec3(distance) * 16.0 + inSection - eye;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    float spherical = length(position);
    float cylindrical = max(length(position.xz), abs(position.y));
    float visible = min(1.0 - share(spherical, fog.x, fog.y), 1.0 - share(cylindrical, fog.z, fog.w));
    if (range > 0.0) visible = min(visible, 1.0 - share(spherical, range * 0.7, range));
    // Where both apply, missing rights are the more important information
    vec3 color = unpackColor((kind & DENIED) != 0u ? TextureMat[2].x : TextureMat[2].y);
    // "Improved Transparency" breaks what lies behind anything fainter than one percent
    vertexColor = vec4(color, max(TextureMat[2].z * visible, 3.0 / 255.0));
}
