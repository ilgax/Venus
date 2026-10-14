#version 330
#extension GL_ARB_separate_shader_objects : require

// Venus GUI graph: one quad per segment between two samples. The fragment shader rebuilds the smoothstep curve
// between the two sample heights from their end slopes, draws an anti-aliased line along it and fills the area underneath.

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
// Line colour at this end of the segment.
layout(location = 1) in vec4 Color;
// x: distance from the segment start, y: height, both in GUI units.
layout(location = 2) in vec2 UV0;
// Chart floor and chart height, in GUI units.
layout(location = 3) in ivec2 UV1;
// Curve slope at the segment start and end, as height change per whole segment, in 1/32 GUI units.
layout(location = 4) in ivec2 UV2;
// Curve height at the segment start and end, in GUI units.
layout(location = 5) in vec2 UV3;
// x: half line thickness / 4, y: area strength at the chart top.
layout(location = 6) in vec4 Normal;
// Segment width, in GUI units.
layout(location = 7) in float LineWidth;

layout(location = 0) out vec2 localPos;
layout(location = 1) out vec4 lineColor;
layout(location = 2) out vec2 ends;
// x: floor, y: chart height, z: segment width, w: half line thickness.
layout(location = 3) out vec4 chart;
layout(location = 4) out float areaStrength;
layout(location = 5) out vec2 slopes;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    localPos = UV0;
    lineColor = Color;
    ends = UV3;
    chart = vec4(float(UV1.x), float(UV1.y), LineWidth, Normal.x * 4.0);
    areaStrength = Normal.y;
    slopes = vec2(UV2) / 32.0;
}
