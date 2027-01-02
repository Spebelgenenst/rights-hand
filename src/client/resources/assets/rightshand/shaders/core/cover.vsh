#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) out float strength;

// It was renamed in 26.3
#ifdef CORNER_IS_ID
#define CORNER gl_VertexID
#else
#define CORNER gl_VertexIndex
#endif

// One triangle over the whole screen. Every strength has its own one, from 0 to 255.
void main() {
    int corner = CORNER % 3;
    gl_Position = vec4(corner == 1 ? 3.0 : -1.0, corner == 2 ? 3.0 : -1.0, 0.0, 1.0);
    strength = float(CORNER / 3) / 255.0;
}
