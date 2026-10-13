#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec2 localPos;
layout(location = 1) in vec4 fillTop;
layout(location = 2) in vec4 fillBottom;
layout(location = 3) in vec4 borderColor;
layout(location = 4) in vec4 shape;
layout(location = 5) in vec2 effect;

layout(location = 0) out vec4 fragColor;

// Distance from p to the edge of a rounded box centred on the origin: negative inside, positive outside.
float roundedBoxDistance(vec2 p, vec2 halfSize, float radius) {
    vec2 q = abs(p) - halfSize + radius;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - radius;
}

// Straight-alpha "source over destination".
vec4 over(vec4 src, vec4 dst) {
    float a = src.a + dst.a * (1.0 - src.a);
    if (a <= 0.0) {
        return vec4(0.0);
    }
    return vec4((src.rgb * src.a + dst.rgb * dst.a * (1.0 - src.a)) / a, a);
}

void main() {
    vec2 halfSize = shape.xy;
    float radius = shape.z;
    float borderWidth = shape.w;
    float softness = effect.y;

    float d = roundedBoxDistance(localPos, halfSize, radius);
    // Width of one screen pixel in GUI units, so the edge stays one pixel soft at any GUI scale or zoom.
    float aa = max(fwidth(d), 1e-4);
    float coverage = clamp(0.5 - d / aa, 0.0, 1.0);

    vec4 color;
    if (softness > 0.0) {
        // Shadow: full strength inside the shape, smooth falloff over `softness` outside it.
        float t = clamp(d / softness, 0.0, 1.0);
        float falloff = 1.0 - t * t * (3.0 - 2.0 * t);
        float cutout = effect.x > 0.5 ? 1.0 - coverage : 1.0;
        color = vec4(fillTop.rgb, fillTop.a * falloff * cutout);
    } else {
        float glass = effect.x;
        float v = clamp((localPos.y + halfSize.y) / max(2.0 * halfSize.y, 1e-4), 0.0, 1.0);
        vec4 fill = mix(fillTop, fillBottom, v);
        if (glass > 0.0) {
            // Light from above: a sheen that fades out by 55% of the height.
            fill = over(vec4(1.0, 1.0, 1.0, 0.17 * glass * clamp(1.0 - v / 0.55, 0.0, 1.0)), fill);
        }

        vec4 border = borderColor;
        if (glass > 0.0) {
            // The rim catches the light at the top-left and fades towards the bottom-right.
            float u = clamp((localPos.x + halfSize.x) / max(2.0 * halfSize.x, 1e-4), 0.0, 1.0);
            border.a *= mix(1.0, mix(1.0, 0.16, (u + v) * 0.5), glass);
        }

        float inner = borderWidth > 0.0 ? clamp(0.5 - (d + borderWidth) / aa, 0.0, 1.0) : coverage;
        float fillAlpha = fill.a * inner;
        float borderAlpha = border.a * (coverage - inner);
        float alpha = fillAlpha + borderAlpha;
        color = alpha > 0.0 ? vec4((fill.rgb * fillAlpha + border.rgb * borderAlpha) / alpha, alpha) : vec4(0.0);
    }

    if (color.a <= 0.0) {
        discard;
    }
    fragColor = color * ColorModulator;
}
