#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec2 markPos;
// The mark's colour (the theme accent), with the logo's alpha.
layout(location = 1) in vec4 gold;
// Second colour; the mark is one colour, so it is unused.
layout(location = 2) in vec4 rose;
// How much of the line is drawn (0..1), from t = 0 along the curve; the mark draws itself with it.
layout(location = 3) in float rise;

layout(location = 0) out vec4 fragColor;

// Mirrors LogoMark: keep the numbers in step.
const float RADIUS = 52.0;
const float LOOP = 0.42;
const float STROKE = 7.0;
const int SEGMENTS = 120;
const float TAU = 6.28318530718;

// The five-loop path, z(t) = e^(it) + LOOP e^(-4it), scaled so the loop tips sit RADIUS from the centre.
vec2 curvePoint(float t) {
    return vec2(cos(t) + LOOP * cos(4.0 * t), sin(t) - LOOP * sin(4.0 * t)) * (RADIUS / (1.0 + LOOP));
}

float segmentDistance(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    float len = dot(ab, ab);
    float t = len > 0.0 ? clamp(dot(p - a, ab) / len, 0.0, 1.0) : 0.0;
    return length(p - (a + ab * t));
}

void main() {
    vec2 p = markPos;
    // Mirrors LogoMark.distance: whole segments up to the drawn fraction, then part of the next one.
    float end = clamp(rise, 0.0, 1.0) * float(SEGMENTS);
    if (end <= 0.0) {
        discard;
    }
    float best = 1e9;
    vec2 previous = curvePoint(0.0);
    for (int i = 1; i <= SEGMENTS; i++) {
        if (float(i - 1) >= end) {
            break;
        }
        vec2 next = curvePoint(TAU * float(i) / float(SEGMENTS));
        if (float(i) > end) {
            next = mix(previous, next, end - float(i - 1));
        }
        best = min(best, segmentDistance(p, previous, next));
        previous = next;
    }
    float d = best - STROKE;

    // One screen pixel in mark units keeps the edge one pixel soft at any size.
    float aa = max(fwidth(d), 1e-4);
    float coverage = clamp(0.5 - d / aa, 0.0, 1.0);
    if (coverage <= 0.0) {
        discard;
    }
    fragColor = vec4(gold.rgb, gold.a * coverage) * ColorModulator;
}
