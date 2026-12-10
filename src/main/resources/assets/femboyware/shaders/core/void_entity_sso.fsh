#version 330
#extension GL_ARB_separate_shader_objects : require

// Void theme (26.3): an entity's skin replaced by a moving void. See VoidThemeModule.

#include <minecraft:globals.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 5) in vec4 overlayColor;
layout(location = 2) in vec4 vertexColor;
layout(location = 6) in vec2 texCoord0;

layout(location = 0) out vec4 fragColor;

// The look's settings, packed by VoidThemeModule into the texture matrix (unused otherwise here):
// [0] = colour + style, [1] = second colour + speed, [2] = detail colour + detail, [3] = stars, scale, brightness, time

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x), mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    mat2 m = mat2(1.6, 1.2, -1.2, 1.6);
    for (int i = 0; i < 5; i++) {
        v += a * noise(p);
        p = m * p;
        a *= 0.5;
    }
    return v;
}

mat2 rot(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, -s, s, c);
}

// A star in some cells of a grid, twinkling, with a soft halo
float starLayer(vec2 p, float t, float density) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    float h = hash12(cell);
    if (h > density) return 0.0;
    vec2 pos = 0.2 + 0.6 * hash22(cell + 7.0);
    float d = length(f - pos);
    float twinkle = 0.6 + 0.4 * sin(t * (1.5 + h * 4.0) + h * 60.0);
    float size = 0.02 + 0.05 * hash12(cell + 3.0);
    return (smoothstep(size, 0.0, d) + smoothstep(size * 6.0, 0.0, d) * 0.15) * twinkle;
}

// Three layers of stars drifting at different speeds, so they have depth
vec3 stars(vec2 uv, float t, float amount, vec3 tint) {
    vec3 c = vec3(0.0);
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        vec2 drift = vec2(0.01, 0.004) * t * (fi + 1.0);
        float s = starLayer(uv * (16.0 + fi * 14.0) + drift + fi * 13.7, t, amount * 0.5);
        c += s * mix(vec3(1.0), tint, 0.3 + fi * 0.2) * (1.0 - fi * 0.25);
    }
    return c;
}

// Deep space: a nebula folding in on itself between the two colours, full of stars
vec3 styleVoid(vec2 uv, float t, vec3 a, vec3 b, float starAmount) {
    vec2 q = uv * 3.4 + vec2(0.06, -0.04) * t;
    float n = fbm(q + fbm(q * 1.7 - t * 0.08) * 1.6);
    float n2 = fbm(q * 2.3 + 4.0 + t * 0.06);
    vec3 nebula = mix(a, b, smoothstep(0.3, 0.75, n2));
    float glow = pow(smoothstep(0.25, 0.85, n), 1.8);
    return a * 0.12 + nebula * glow * 1.35 + stars(uv, t, starAmount, b) * 1.3;
}

// Like an end portal: many layers of little streaks, each turned its own way and drifting at its own pace
vec3 stylePortal(vec2 uv, float t, vec3 a, vec3 b, float starAmount) {
    vec3 c = a * 0.1;
    for (int i = 0; i < 12; i++) {
        float fi = float(i);
        vec2 p = rot(fi * fi * 4321.0 + fi * 9.0) * uv * (9.0 + fi * 2.0);
        p.y += t * (0.25 + fi * 0.05);
        vec2 cell = floor(p);
        vec2 f = fract(p);
        float h = hash12(cell + fi * 31.0);
        float on = step(0.78 - starAmount * 0.16, h);
        float streak = smoothstep(0.12, 0.0, abs(f.x - 0.5)) * smoothstep(0.5, 0.0, abs(f.y - 0.5));
        c += mix(a, b, fract(h * 7.3 + fi * 0.13)) * on * streak * (1.3 - fi * 0.07) * 0.7;
    }
    return c;
}

// A spiral galaxy turning round the middle of the screen
vec3 styleGalaxy(vec2 uv, float t, vec3 a, vec3 b, float starAmount) {
    float r = length(uv);
    float angle = atan(uv.y, uv.x);
    float arms = pow(0.5 + 0.5 * cos(2.0 * angle - log(r + 0.001) * 6.0 + t * 0.6), 3.0);
    float dust = fbm(vec2(angle * 2.0, r * 6.0 - t * 0.2) + 3.0);
    vec3 armColor = mix(b, a, smoothstep(0.0, 0.6, r));
    vec3 c = a * 0.08 + armColor * arms * (0.6 + dust) * exp(-r * 1.2) * 1.2;
    c += mix(a, b, 0.6) * exp(-r * 7.0) * 0.55;
    return c + stars(uv, t, starAmount, b) * 0.8;
}

// Black, with a faint grid scrolling up and a colour sweep through it
vec3 styleNeon(vec2 uv, float t, vec3 a, vec3 b) {
    vec2 g = abs(fract(uv * 6.0 + vec2(0.0, t * 0.2)) - 0.5);
    float line = smoothstep(0.03, 0.0, min(g.x, g.y));
    float sweep = 0.5 + 0.5 * sin(uv.y * 3.0 - t * 2.0);
    return vec3(0.01) + mix(a, b, sweep) * line * 0.25;
}

// Falling code: columns of flickering glyphs, a bright head in the second colour and a fading trail
vec3 styleDigital(vec2 uv, float t, vec3 a, vec3 b) {
    vec2 p = uv * 42.0;
    vec2 cell = floor(p);
    vec2 f = fract(p);
    float column = hash12(vec2(cell.x, 7.0));
    float head = fract(column * 13.0 - t * (3.0 + column * 6.0) / 42.0 * 0.6);
    float behind = fract(fract(cell.y / 30.0 + column * 5.0) - head);
    float trail = pow(1.0 - behind, 6.0);
    vec2 sub = floor(f * vec2(3.0, 5.0));
    float change = floor(t * (2.0 + column * 3.0) + hash12(cell) * 10.0);
    float bit = step(0.45, hash12(cell * 1.31 + sub * 0.17 + change));
    float inside = step(0.1, f.x) * step(f.x, 0.9) * step(0.08, f.y) * step(f.y, 0.92);
    vec3 color = mix(a, b, smoothstep(0.08, 0.0, behind));
    return vec3(0.005) + color * bit * inside * trail * 1.3 + a * trail * 0.04;
}

// Flat colour, breathing slowly between the two
vec3 styleSolid(vec2 uv, float t, vec3 a, vec3 b, float starAmount) {
    vec3 c = mix(a, b, 0.5 + 0.5 * sin(t * 0.8 + uv.y * 2.0)) * 0.85;
    return c + stars(uv, t, starAmount, vec3(1.0)) * 0.5;
}

// How differently two pixels are coloured, counting only when the other one is solid too: the rim of a
// see-through hole (the hat, jacket and sleeve layers are full of them) isn't one of the mob's features
float colourStep(vec4 centre, vec4 other) {
    return abs(dot(centre.rgb - other.rgb, vec3(0.299, 0.587, 0.114))) * step(0.1, other.a);
}

// Where the skin's colours change sharply (eyes, mouths, clothes, armour seams): the mob's features as lines
float features(vec2 coord, vec4 centre) {
    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    float change = colourStep(centre, texture(Sampler0, coord - vec2(texel.x, 0.0)))
        + colourStep(centre, texture(Sampler0, coord + vec2(texel.x, 0.0)))
        + colourStep(centre, texture(Sampler0, coord - vec2(0.0, texel.y)))
        + colourStep(centre, texture(Sampler0, coord + vec2(0.0, texel.y)));
    return smoothstep(0.25, 0.7, change);
}

void main() {
    vec4 skin = texture(Sampler0, texCoord0);
    // The skin's see-through pixels stay holes, so the shape is exactly the mob's
    if (skin.a < 0.1) {
        discard;
    }
    vec3 a = TextureMat[0].rgb;
    int style = int(TextureMat[0].a + 0.5);
    vec3 b = TextureMat[1].rgb;
    float t = TextureMat[3].w * TextureMat[1].a;
    float starAmount = TextureMat[3].x;

    float detail = TextureMat[2].a;
    vec2 uv;
    if (detail < 0.0) {
        // The sky (Astral Sky): each spot in it has its own place in the pattern, given as its texture
        // coordinate, so it stays where it is in the sky as you look round
        uv = texCoord0 * 1.2 / max(TextureMat[3].y, 0.05);
    } else {
        // Fixed to the screen, so the body reads as a hole into somewhere else
        uv = (gl_FragCoord.xy - 0.5 * ScreenSize) / max(ScreenSize.y, 1.0) / max(TextureMat[3].y, 0.05);
    }

    vec3 color;
    if (style == 1) {
        color = stylePortal(uv, t, a, b, starAmount);
    } else if (style == 2) {
        color = styleGalaxy(uv, t, a, b, starAmount);
    } else if (style == 3) {
        color = styleNeon(uv, t, a, b);
    } else if (style == 4) {
        color = styleDigital(uv, t, a, b);
    } else if (style == 5) {
        color = styleSolid(uv, t, a, b, starAmount);
    } else {
        color = styleVoid(uv, t, a, b, starAmount);
    }
    if (detail > 0.0) {
        color += TextureMat[2].rgb * features(texCoord0, skin) * detail;
    }
    // A little of the model's own lighting, so the faces of a body still read as 3D
    float light = max(vertexColor.r, max(vertexColor.g, vertexColor.b));
    color *= mix(0.6, 1.05, clamp(light, 0.0, 1.0));
    color *= TextureMat[3].z;
    // Still flashes red when hurt, like vanilla
    color = mix(overlayColor.rgb, color, overlayColor.a);
    fragColor = vec4(color, 1.0);
}
