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
    vec4 Tint;   // rgb tint; a = 0: each player's own colour, read from the mask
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

// What's behind the player, guessed from the nearest pixels around them in eight directions. The
// steps grow with the screen, so a player right up close (half the screen wide) still finds the world
// round them instead of falling back to their own skin.
vec3 behind(vec2 uv, vec2 px, vec3 fallback) {
    vec3 sum = vec3(0.0);
    float weight = 0.0;
    float reach = max(1.0, InSize.y / 720.0);
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398 + 0.39;
        vec2 dir = vec2(cos(a), sin(a)) * px * reach;
        for (int s = 1; s <= 26; s++) {
            vec2 q = uv + dir * float(s * s) * 0.9;
            if (q.x < 0.0 || q.y < 0.0 || q.x > 1.0 || q.y > 1.0) break;
            if (maskAt(q) < 0.5) {
                float w = 1.0 / float(s);
                sum += texture(InSampler, q).rgb * w;
                weight += w;
                break;
            }
        }
    }
    return weight > 0.0 ? sum / weight : fallback;
}

void main() {
    vec2 px = 1.0 / InSize;
    vec3 color = texture(InSampler, texCoord).rgb;
    float m = maskAt(texCoord);

    float hi = m, lo = m;
    vec3 nearCol = vec3(0.0);
    float nearW = 0.0;
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.785398;
        vec2 q = texCoord + vec2(cos(a), sin(a)) * px * 1.6;
        float s = maskAt(q);
        hi = max(hi, s);
        lo = min(lo, s);
        nearCol += texture(MaskSampler, q).rgb * s;
        nearW += s;
    }
    float outline = hi - lo;

    float glow = 0.0;
    for (int r = 1; r <= 3; r++) {
        for (int i = 0; i < 8; i++) {
            float a = float(i) * 0.785398 + float(r) * 0.4;
            vec2 q = texCoord + vec2(cos(a), sin(a)) * px * float(r) * 5.0;
            float s = maskAt(q);
            glow += s;
            nearCol += texture(MaskSampler, q).rgb * s * 0.25;
            nearW += s * 0.25;
        }
    }
    glow /= 24.0;

    // One colour for everyone, or each player's own from the glow buffer
    vec3 tint = Tint.rgb;
    if (Tint.a < 0.5) {
        if (m > 0.5) tint = texture(MaskSampler, texCoord).rgb;
        else if (nearW > 0.0) tint = nearCol / nearW;
    }

    vec3 col = color;
    if (m > 0.5) {
        // Edges of each body part, from the skin's own shading
        float gx = lumaAt(texCoord + vec2(px.x, 0)) - lumaAt(texCoord - vec2(px.x, 0));
        float gy = lumaAt(texCoord + vec2(0, px.y)) - lumaAt(texCoord - vec2(0, px.y));
        float inner = smoothstep(0.1, 0.32, length(vec2(gx, gy)));
        float l = dot(color, Luma);
        vec3 back = behind(texCoord, px, mix(vec3(0.55), tint, 0.35));
        // Tinted glass: a solid wash of the colour, the world faintly through it, the body's shading on top
        vec3 body = mix(back, tint * (0.35 + 0.75 * l), 0.4 + 0.3 * Params.x);
        float sheen = pow(0.5 + 0.5 * sin((texCoord.x + texCoord.y) * 8.0 - Params.w * 1.5), 12.0) * 0.12;
        body += tint * sheen;
        col = body + mix(tint, vec3(1.0), 0.5) * inner * 0.7 * Params.y;
    }
    // Bright rim, whiter in the middle of the line
    col = mix(col, mix(tint, vec3(1.0), 0.55), clamp(outline * 1.2 * Params.y, 0.0, 1.0));
    col += tint * glow * (1.0 - m) * Params.z;
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
