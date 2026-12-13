#version 330
#extension GL_ARB_separate_shader_objects : require

// Glass Players: other players turn to tinted glass with glowing edges. Mask is the game's
// glowing-entity silhouette buffer.

uniform sampler2D InSampler;
uniform sampler2D MaskSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform GlassConfig {
    vec4 Tint;   // rgb tint
    vec4 Params; // x = glass tint, y = edge glow, z = outer glow, w = time
};

layout(location = 0) out vec4 fragColor;

const vec3 Luma = vec3(0.299, 0.587, 0.114);

float maskAt(vec2 uv) {
    vec4 c = texture(MaskSampler, uv);
    return step(0.02, max(c.a, max(c.r, max(c.g, c.b))));
}

float lumaAt(vec2 uv) {
    return dot(texture(InSampler, uv).rgb, Luma);
}

// What's behind the player, guessed from the nearest pixels around them in eight directions
vec3 behind(vec2 uv, vec2 px) {
    vec3 sum = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398 + 0.39;
        vec2 dir = vec2(cos(a), sin(a)) * px;
        for (int s = 1; s <= 14; s++) {
            vec2 q = uv + dir * float(s * s) * 0.9;
            if (maskAt(q) < 0.5) {
                float w = 1.0 / float(s);
                sum += texture(InSampler, q).rgb * w;
                weight += w;
                break;
            }
        }
    }
    return weight > 0.0 ? sum / weight : texture(InSampler, uv).rgb * 0.5;
}

void main() {
    vec2 px = 1.0 / InSize;
    vec3 color = texture(InSampler, texCoord).rgb;
    float m = maskAt(texCoord);

    float hi = m, lo = m;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398;
        float s = maskAt(texCoord + vec2(cos(a), sin(a)) * px * 1.6);
        hi = max(hi, s);
        lo = min(lo, s);
    }
    float outline = hi - lo;

    float glow = 0.0;
    for (int r = 1; r <= 3; r++) {
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785398 + float(r) * 0.4;
            glow += maskAt(texCoord + vec2(cos(a), sin(a)) * px * float(r) * 5.0);
        }
    }
    glow /= 24.0;

    vec3 col = color;
    if (m > 0.5) {
        // Edges of each body part, from the skin's own shading
        float gx = lumaAt(texCoord + vec2(px.x, 0)) - lumaAt(texCoord - vec2(px.x, 0));
        float gy = lumaAt(texCoord + vec2(0, px.y)) - lumaAt(texCoord - vec2(0, px.y));
        float inner = smoothstep(0.14, 0.4, length(vec2(gx, gy)));
        float l = dot(color, Luma);
        vec3 back = behind(texCoord, px);
        // Clear glass: what's behind, lightly tinted, a faint hint of the body's shading
        vec3 body = back * mix(vec3(1.0), Tint.rgb, 0.35) + Tint.rgb * 0.1;
        body += Tint.rgb * (l - 0.4) * 0.3 * Params.x;
        float sheen = pow(0.5 + 0.5 * sin((texCoord.x + texCoord.y) * 8.0 - Params.w * 1.5), 12.0) * 0.12;
        body += Tint.rgb * sheen;
        col = body + mix(Tint.rgb, vec3(1.0), 0.35) * inner * 0.4 * Params.y;
    }
    // Bright rim, whiter in the middle of the line
    col = mix(col, mix(Tint.rgb, vec3(1.0), 0.45), clamp(outline * Params.y, 0.0, 1.0));
    col += Tint.rgb * glow * (1.0 - m) * Params.z;
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
