#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec2 markPos;
layout(location = 1) in vec4 gold;
layout(location = 2) in vec4 rose;
layout(location = 3) in float rise;

layout(location = 0) out vec4 fragColor;

// Mirrors LogoMark: keep the numbers in step.
const float EXTENT = 60.0;
const float STROKE = 5.0;
const float ARM = 5.0;
const float ARC_RADIUS = 40.0;
const float BAR = 52.0;
const float ARM_END = 52.0;
const vec3 PLANET = vec3(30.0, -27.0, 16.0);
const vec3 MOON = vec3(-30.0, 27.0, 8.0);

float segmentDistance(vec2 p, vec2 a, vec2 b) {
    vec2 ab = b - a;
    float t = clamp(dot(p - a, ab) / dot(ab, ab), 0.0, 1.0);
    return length(p - (a + ab * t));
}

// The upper arm: down from the top, then a quarter circle sweeping left onto the horizon.
float armDistance(vec2 p) {
    float straight = segmentDistance(p, vec2(ARM, -ARM_END), vec2(ARM, -ARC_RADIUS));
    vec2 c = vec2(ARM - ARC_RADIUS, -ARC_RADIUS);
    float arc;
    if (p.x >= c.x && p.y >= c.y) {
        arc = abs(length(p - c) - ARC_RADIUS);
    } else {
        arc = min(length(p - vec2(ARM, -ARC_RADIUS)), length(p - vec2(c.x, 0.0)));
    }
    return min(straight, arc);
}

void main() {
    vec2 p = markPos;
    float lift = 1.0 - clamp(rise, 0.0, 1.0);
    float bar = segmentDistance(p, vec2(-BAR, 0.0), vec2(BAR, 0.0)) - STROKE;
    float top = armDistance(p) - STROKE;
    // The lower arm is the upper one turned half a turn.
    float bottom = armDistance(-p) - STROKE;
    float planet = length(p - vec2(PLANET.x, PLANET.y + lift * 10.0)) - PLANET.z;
    float moon = length(p - vec2(MOON.x, MOON.y + lift * 6.0)) - MOON.z;
    float d = min(min(bar, min(top, bottom)), min(planet, moon));

    // One screen pixel in mark units keeps the edge one pixel soft at any size.
    float aa = max(fwidth(d), 1e-4);
    float coverage = clamp(0.5 - d / aa, 0.0, 1.0);
    if (coverage <= 0.0) {
        discard;
    }
    vec4 color = mix(gold, rose, clamp((p.x + p.y) / (4.0 * EXTENT) + 0.5, 0.0, 1.0));
    fragColor = vec4(color.rgb, color.a * coverage) * ColorModulator;
}
