#version 330
#extension GL_ARB_separate_shader_objects : require

// Venus GUI shape: one quad per rounded rectangle. The quad carries the whole shape description in its vertex
// attributes and the fragment shader works out the edge from a signed distance, so fills, borders, gradients and
// soft shadows are a single quad instead of a stack of one-pixel fills.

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
// Fill colour at the top edge.
layout(location = 1) in vec4 Color;
// Position of this corner relative to the shape centre, in GUI units.
layout(location = 2) in vec2 UV0;
// Fill colour at the bottom edge, ARGB packed into two shorts.
layout(location = 3) in ivec2 UV1;
// Border colour, ARGB packed into two shorts.
layout(location = 4) in ivec2 UV2;
// Half width and half height of the shape, in GUI units.
layout(location = 5) in vec2 UV3;
// x: border width / 4, y: glass light (or shadow cut-out), z: shadow softness / 64 for a shadow; for a plain shape
// 0, or -1 when the fill gradient runs left to right instead of top to bottom.
layout(location = 6) in vec4 Normal;
// Corner radius, in GUI units.
layout(location = 7) in float LineWidth;

layout(location = 0) out vec2 localPos;
layout(location = 1) out vec4 fillTop;
layout(location = 2) out vec4 fillBottom;
layout(location = 3) out vec4 borderColor;
// x, y: half size, z: radius, w: border width.
layout(location = 4) out vec4 shape;
// x: glass light or shadow cut-out, y: shadow softness (negative: horizontal gradient).
layout(location = 5) out vec2 effect;

vec4 unpackArgb(ivec2 halves) {
    int high = halves.x & 0xFFFF;
    int low = halves.y & 0xFFFF;
    return vec4(float(high & 0xFF), float(low >> 8), float(low & 0xFF), float(high >> 8)) / 255.0;
}

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    localPos = UV0;
    fillTop = Color;
    fillBottom = unpackArgb(UV1);
    borderColor = unpackArgb(UV2);
    shape = vec4(UV3, LineWidth, Normal.x * 4.0);
    effect = vec2(Normal.y, Normal.z * 64.0);
}
