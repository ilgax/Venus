#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec2 iconPos;
layout(location = 1) in vec4 color;
layout(location = 2) in float kind;
layout(location = 3) in float stroke;

layout(location = 0) out vec4 fragColor;

// Mirrors IconPipeline: keep the numbers in step. Sizes are GUI units for a 9-unit icon.
const float CLOSE_ARM = 2.9;
const float GEAR_RADIUS = 3.0;
const float GEAR_TOOTH = 1.2;
const float GEAR_TEETH = 8.0;
const float GEAR_HOLE = 1.25;

float segmentDistance(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    float t = clamp(dot(p - a, ab) / dot(ab, ab), 0.0, 1.0);
    return length(p - (a + ab * t));
}

// A cross of two round-capped strokes.
float closeDistance(vec2 p) {
    float a = segmentDistance(p, vec2(-CLOSE_ARM), vec2(CLOSE_ARM));
    float b = segmentDistance(p, vec2(-CLOSE_ARM, CLOSE_ARM), vec2(CLOSE_ARM, -CLOSE_ARM));
    return min(a, b) - stroke * 0.5;
}

// A filled cog: a disc with square-ish teeth around it and a hole in the middle.
float gearDistance(vec2 p) {
    float r = length(p);
    float angle = atan(p.y, p.x);
    // Teeth: a smoothed square wave around the rim.
    float wave = smoothstep(-0.25, 0.25, cos(angle * GEAR_TEETH));
    float outer = r - (GEAR_RADIUS + GEAR_TOOTH * wave);
    return max(outer, GEAR_HOLE - r);
}

void main() {
    float d = kind < 0.5 ? closeDistance(iconPos) : gearDistance(iconPos);
    // One screen pixel in GUI units keeps the edge one pixel soft at any scale.
    float aa = max(fwidth(d), 1e-4);
    float coverage = clamp(0.5 - d / aa, 0.0, 1.0);
    if (coverage <= 0.0) {
        discard;
    }
    fragColor = vec4(color.rgb, color.a * coverage) * ColorModulator;
}
