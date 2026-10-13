#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec2 localPos;
layout(location = 1) in vec4 lineColor;
layout(location = 2) in vec2 ends;
layout(location = 3) in vec4 chart;
layout(location = 4) in float areaStrength;

layout(location = 0) out vec4 fragColor;

void main() {
    float floorY = chart.x;
    float chartHeight = max(chart.y, 1e-4);
    float segmentWidth = max(chart.z, 1e-4);
    float halfThickness = chart.w;

    // Smoothstep between the two samples, and its slope, so the line keeps an even thickness on steep parts.
    float u = clamp(localPos.x / segmentWidth, 0.0, 1.0);
    float curveY = mix(ends.x, ends.y, u * u * (3.0 - 2.0 * u));
    float slope = (ends.y - ends.x) * 6.0 * u * (1.0 - u) / segmentWidth;
    float dist = abs(localPos.y - curveY) / sqrt(1.0 + slope * slope);

    // One screen pixel in GUI units keeps the edges one pixel soft at any GUI scale.
    float aa = max(fwidth(localPos.y), 1e-4);
    float lineCoverage = clamp((halfThickness - dist) / aa + 0.5, 0.0, 1.0);

    // Area: fades from `areaStrength` at the chart top to nothing at the floor, only below the curve.
    float below = clamp((localPos.y - curveY) / aa + 0.5, 0.0, 1.0);
    float area = areaStrength * clamp((floorY - localPos.y) / chartHeight, 0.0, 1.0) * below;

    // Line over area, both in the line colour.
    float alpha = lineCoverage + area * (1.0 - lineCoverage);
    alpha *= lineColor.a;
    if (alpha <= 0.0) {
        discard;
    }
    fragColor = vec4(lineColor.rgb, alpha) * ColorModulator;
}
