#version 330
#extension GL_ARB_separate_shader_objects : require

// Venus logo (the five-loop path of Venus): one quad over the mark's 120 x 120 unit box. The fragment shader draws the mark from
// its signed distance (LogoMark.distance on the CPU side), so it is smooth at any GUI scale.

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
// The mark's colour, with the logo's alpha.
layout(location = 1) in vec4 Color;
// Position in the mark's units, y down.
layout(location = 2) in vec2 UV0;
// Second colour (unused by the mark), ARGB packed into two shorts.
layout(location = 3) in ivec2 UV1;
// Unused; present so the vertex format matches what BufferBuilder fills.
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec2 UV3;
// y: rise (0..1), the panel's opening progress.
layout(location = 6) in vec4 Normal;
layout(location = 7) in float LineWidth;

layout(location = 0) out vec2 markPos;
layout(location = 1) out vec4 gold;
layout(location = 2) out vec4 rose;
layout(location = 3) out float rise;

vec4 unpackArgb(ivec2 halves) {
    int high = halves.x & 0xFFFF;
    int low = halves.y & 0xFFFF;
    return vec4(float(high & 0xFF), float(low >> 8), float(low & 0xFF), float(high >> 8)) / 255.0;
}

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    markPos = UV0;
    gold = Color;
    rose = unpackArgb(UV1);
    rise = Normal.y;
}
