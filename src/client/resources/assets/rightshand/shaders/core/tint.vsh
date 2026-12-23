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

// The same as in RegionColor.java
const int COLORS[21] = int[21](
    0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA, 0x555555, 0x5555FF, 0x55FF55,
    0x55FFFF, 0xFF0000, 0xFF55FF, 0xFFFF55, 0xFFFFFF, 0xFF00FF, 0x9AC0CD, 0xBFFF00, 0xFF69B4, 0x8B4513
);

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

    uint kind = (Corner.x >> 22u & 3u) & shown;
    uint cornerLayer = Corner.x >> 24u & 3u;
    if (kind == 0u || cornerLayer != DRY && cornerLayer != layer) {
        // All corners at the same spot, so nothing is drawn
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        vertexColor = vec4(0.0);
        return;
    }

    vec3 inSection = vec3(Corner.x & 2047u, Corner.x >> 11u & 2047u, Corner.y & 2047u) / 64.0 - 8.0;
    ivec3 section = ivec3((Corner.y >> 11u & 63u) << 1u | Corner.x >> 31u, Corner.y >> 17u & 255u, Corner.y >> 25u);
    // Only the lowest bits are known, the closest section with these bits is the right one
    const ivec3 HALF = ivec3(64, 128, 64);
    ivec3 distance = (section - ivec3(eyeSection) + HALF & HALF * 2 - 1) - HALF;
    vec3 position = vec3(distance) * 16.0 + inSection - eye;
    gl_Position = ProjMat * ModelViewMat * vec4(position, 1.0);

    float spherical = length(position);
    float cylindrical = max(length(position.xz), abs(position.y));
    float visible = min(1.0 - share(spherical, fog.x, fog.y), 1.0 - share(cylindrical, fog.z, fog.w));
    if (range > 0.0) visible = min(visible, 1.0 - share(spherical, range * 0.7, range));
    // Where both apply, missing rights are the more important information
    bool denied = (kind & DENIED) != 0u;
    uint ownColor = Corner.x >> 26u & 31u;
    vec3 color = unpackColor(ownColor != 0u ? float(COLORS[ownColor - 1u]) : denied ? TextureMat[2].x : TextureMat[2].y);
    uint percent = uint(TextureMat[2].z);
    float tint = float(denied ? percent >> 8u : percent & 255u) / 100.0;
    // "Improved Transparency" breaks what lies behind anything fainter than one percent
    vertexColor = vec4(color, max(tint * visible, 3.0 / 255.0));
}
