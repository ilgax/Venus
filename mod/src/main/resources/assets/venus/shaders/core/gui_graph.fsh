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
layout(location = 5) in vec2 slopes;

layout(location = 0) out vec4 fragColor;

void main() {
    float floorY = chart.x;
    float chartHeight = max(chart.y, 1e-4);
    float segmentWidth = max(chart.z, 1e-4);
    float halfThickness = chart.w;

    // Cubic Hermite between the two samples (ChartMath.hermite), and its slope, so the line keeps an even
    // thickness on steep parts.
    float u = clamp(localPos.x / segmentWidth, 0.0, 1.0);
    float u2 = u * u;
    float u3 = u2 * u;
    float curveY = (2.0 * u3 - 3.0 * u2 + 1.0) * ends.x + (u3 - 2.0 * u2 + u) * slopes.x
        + (3.0 * u2 - 2.0 * u3) * ends.y + (u3 - u2) * slopes.y;
    float slope = ((6.0 * u2 - 6.0 * u) * (ends.x - ends.y) + (3.0 * u2 - 4.0 * u + 1.0) * slopes.x
        + (3.0 * u2 - 2.0 * u) * slopes.y) / segmentWidth;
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
