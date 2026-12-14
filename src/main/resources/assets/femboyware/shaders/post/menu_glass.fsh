#version 330
#extension GL_ARB_separate_shader_objects : require

// Glass Players on the main menu: the same glass as players in game (glass_players.fsh), run over
// the menu's player model as it's drawn on its own. In game the glass mixes in a guess at what's
// behind the player; here the model is left see-through by that much instead (premultiplied
// alpha), so the menu behind really shows through it.

uniform sampler2D InSampler;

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
    if (uv.x < 0.0 || uv.y < 0.0 || uv.x > 1.0 || uv.y > 1.0) return 0.0;
    return step(0.02, texture(InSampler, uv).a);
}

vec3 colorAt(vec2 uv) {
    vec4 c = texture(InSampler, uv);
    return c.a > 0.001 ? c.rgb / c.a : vec3(0.0);
}

float lumaAt(vec2 uv) {
    return dot(colorAt(uv), Luma);
}

void main() {
    vec2 px = 1.0 / InSize;
    vec3 color = colorAt(texCoord);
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

    vec3 tint = Tint.rgb;
    vec3 rgb = vec3(0.0);
    float alpha = 0.0;
    if (m > 0.5) {
        float gx = lumaAt(texCoord + vec2(px.x, 0)) - lumaAt(texCoord - vec2(px.x, 0));
        float gy = lumaAt(texCoord + vec2(0, px.y)) - lumaAt(texCoord - vec2(0, px.y));
        float inner = smoothstep(0.1, 0.32, length(vec2(gx, gy)));
        float l = dot(color, Luma);
        // In game: mix(behind, tinted shading, k); here the menu is the "behind", through alpha
        alpha = 0.4 + 0.3 * Params.x;
        rgb = tint * (0.35 + 0.75 * l) * alpha;
        float sheen = pow(0.5 + 0.5 * sin((texCoord.x + texCoord.y) * 8.0 - Params.w * 1.5), 12.0) * 0.12;
        rgb += tint * sheen;
        rgb += mix(tint, vec3(1.0), 0.5) * inner * 0.7 * Params.y;
    }
    // Bright rim, whiter in the middle of the line
    float rim = clamp(outline * 1.2 * Params.y, 0.0, 1.0);
    rgb = rgb * (1.0 - rim) + mix(tint, vec3(1.0), 0.55) * rim;
    alpha = alpha * (1.0 - rim) + rim;
    // The soft glow round them adds light over the menu
    rgb += tint * glow * (1.0 - m) * Params.z;
    fragColor = vec4(clamp(rgb, 0.0, 1.0), clamp(alpha, 0.0, 1.0));
}
