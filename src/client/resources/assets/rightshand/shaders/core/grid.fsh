#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

// In blocks from the eye
layout(location = 0) in vec3 fromEye;
layout(location = 1) in vec4 vertexColor;
// In blocks from the first corner of the wall
layout(location = 2) in vec2 place;
layout(location = 3) flat in ivec2 size;
// Where the wall starts in the world, the lowest 5 bits. Then whether the start and the end are edges
layout(location = 4) flat in ivec2 start;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

// In pixels. Cells never look smaller, further away lines have more blocks between them instead
const float CELL = 12.0;
const float LINE = 1.4;
const float EDGE = 2.0;
const float INNER_STRENGTH = 0.55;

float share(float value, float start, float end) {
    return value <= start ? 0.0 : value >= end ? 1.0 : (value - start) / (end - start);
}

// The strength of the lines that are this many blocks apart
float lines(float value, float spacing, float pixel) {
    float distance = abs(fract(value / spacing - 0.5) - 0.5) * spacing / pixel;
    return clamp(LINE * 0.5 + 0.5 - distance, 0.0, 1.0);
}

float grid(float value, float pixel) {
    float level = max(log2(pixel * CELL), 0.0);
    float spacing = exp2(min(floor(level), 5.0));
    // Every second line fades away until only the others are left
    float strength = level < 5.0 ? 1.0 - fract(level) : 0.0;
    float next = level < 5.0 ? lines(value, spacing * 2.0, pixel) : lines(value, 32.0, pixel) * clamp(6.0 - level, 0.0, 1.0);
    return max(lines(value, spacing, pixel) * strength, next);
}

float edge(float value, float end, int info, float pixel) {
    float first = (info & 32) != 0 ? clamp(EDGE + 0.5 - value / pixel, 0.0, 1.0) : 0.0;
    float last = (info & 64) != 0 ? clamp(EDGE + 0.5 - (end - value) / pixel, 0.0, 1.0) : 0.0;
    return max(first, last);
}

void main() {
    // The size of a pixel on the wall in blocks
    vec2 pixel = max(vec2(length(vec2(dFdx(place.x), dFdy(place.x))), length(vec2(dFdx(place.y), dFdy(place.y)))), vec2(0.00001));
    vec2 world = place + vec2(start & 31);
    float strength = max(max(grid(world.x, pixel.x), grid(world.y, pixel.y)) * INNER_STRENGTH,
        max(edge(place.x, float(size.x), start.x, pixel.x), edge(place.y, float(size.y), start.y, pixel.y)));

    // The same as in tint.vsh. The texture matrix carries the settings, see GridOverlay.java
    vec4 fog = TextureMat[0];
    float range = TextureMat[1].x;
    float spherical = length(fromEye);
    float cylindrical = max(length(fromEye.xz), abs(fromEye.y));
    float visible = min(1.0 - share(spherical, fog.x, fog.y), 1.0 - share(cylindrical, fog.z, fog.w));
    if (range > 0.0) visible = min(visible, 1.0 - share(spherical, range * 0.7, range));

    vec4 color = vec4(vertexColor.rgb, vertexColor.a * strength * visible);
    // "Improved Transparency" breaks what lies behind anything fainter
    if (color.a < 0.012) {
        discard;
    }
    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif
    fragColor = color;
    #endif
}
