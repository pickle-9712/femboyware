#version 330
#extension GL_ARB_separate_shader_objects : require

// Glass Items: your hand and what's in it turn to tinted glass with glowing edges.
// The hand is found from the depth buffer: wherever its depth changed while the hand drew. That
// works whether or not the game cleared it first (with some mods it doesn't, which turned the
// whole world to glass). Comparing colours instead left speckled holes wherever the hand matched
// what was behind it.

uniform sampler2D InSampler;
uniform sampler2D BeforeSampler;
uniform sampler2D DepthSampler;
uniform sampler2D DepthBeforeSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform GlassConfig {
    vec4 Tint;   // rgb tint; a = 1 when depth is reversed (cleared to 0), 0 when cleared to 1
    vec4 Params; // x = glass tint, y = edge glow, z = outer glow, w = time
};

layout(location = 0) out vec4 fragColor;

const vec3 Luma = vec3(0.299, 0.587, 0.114);

float maskAt(vec2 uv) {
    float now = floor(clamp(texture(DepthSampler, uv).r, 0.0, 1.0) * 16777215.0);
    vec3 packed = floor(texture(DepthBeforeSampler, uv).rgb * 255.0 + 0.5);
    float before = packed.r * 65536.0 + packed.g * 256.0 + packed.b;
    return step(1.5, abs(now - before));
}

float lumaAt(vec2 uv) {
    return dot(texture(InSampler, uv).rgb, Luma);
}

void main() {
    vec2 px = 1.0 / InSize;
    vec3 after = texture(InSampler, texCoord).rgb;
    vec3 before = texture(BeforeSampler, texCoord).rgb;
    float m = maskAt(texCoord);

    // Outline: the mask changes nearby
    float hi = m, lo = m;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398;
        float s = maskAt(texCoord + vec2(cos(a), sin(a)) * px * 1.6);
        hi = max(hi, s);
        lo = min(lo, s);
    }
    float outline = hi - lo;

    // Inner lines: the edges of each face of the item
    float gx = lumaAt(texCoord + vec2(px.x, 0)) - lumaAt(texCoord - vec2(px.x, 0));
    float gy = lumaAt(texCoord + vec2(0, px.y)) - lumaAt(texCoord - vec2(0, px.y));
    float inner = smoothstep(0.1, 0.3, length(vec2(gx, gy))) * m;

    // Soft glow spilling outside
    float glow = 0.0;
    for (int r = 1; r <= 3; r++) {
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785398 + float(r) * 0.4;
            glow += maskAt(texCoord + vec2(cos(a), sin(a)) * px * float(r) * 5.0);
        }
    }
    glow /= 24.0;

    float l = dot(after, Luma);
    // Tinted glass: a solid wash of the colour, the world faintly through it, the item's shading on top
    vec3 body = mix(before, Tint.rgb * (0.4 + 0.8 * l), 0.45 + 0.3 * Params.x);
    float sheen = pow(0.5 + 0.5 * sin((texCoord.x + texCoord.y) * 6.0 - Params.w * 1.5), 12.0) * 0.12;
    body += Tint.rgb * sheen;
    vec3 col = mix(before, body, m);
    vec3 rim = mix(Tint.rgb, vec3(1.0), 0.55);
    col = mix(col, rim, clamp(outline * Params.y, 0.0, 1.0));
    col += rim * inner * 0.7 * Params.y;
    col += Tint.rgb * glow * (1.0 - m) * Params.z;
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
