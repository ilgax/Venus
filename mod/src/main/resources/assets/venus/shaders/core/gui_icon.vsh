#version 330
#extension GL_ARB_separate_shader_objects : require

// Venus icons drawn from a signed distance: one quad per icon, smooth at any GUI scale. The fragment shader picks
// the icon by kind (Normal.x) and strokes it LineWidth GUI units wide.

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

layout(location = 0) in vec3 Position;
// Icon colour.
layout(location = 1) in vec4 Color;
// Position from the icon centre in GUI units, y down.
layout(location = 2) in vec2 UV0;
// Unused; present so the vertex format matches what BufferBuilder fills.
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec2 UV3;
// x: icon kind (0 close, 1 gear).
layout(location = 6) in vec4 Normal;
layout(location = 7) in float LineWidth;

layout(location = 0) out vec2 iconPos;
layout(location = 1) out vec4 color;
layout(location = 2) out float kind;
layout(location = 3) out float stroke;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    iconPos = UV0;
    color = Color;
    kind = Normal.x;
    stroke = LineWidth;
}
