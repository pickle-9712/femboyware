#version 330
#extension GL_ARB_separate_shader_objects : require

// Storm Sky: where nothing was drawn (the sky), a dark storm with glowing tendrils of lightning flowing through it.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform StormConfig {
    vec4 Forward; // camera forward, w = tan(fov / 2)
    vec4 Right;   // camera right, w = aspect
    vec4 Up;      // camera up, w = time in seconds
    vec4 Params;  // x = depth of the sky (1 or 0), y = strength, z = lightning brightness, w = cloud brightness
    vec4 Tint;
};

layout(location = 0) out vec4 fragColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), u.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), u.x), u.y);
}

float fbm(vec2 p) {
    float v = 0.0, a = 0.5;
    mat2 r = mat2(0.8, 0.6, -0.6, 0.8);
    for (int i = 0; i < 5; i++) {
        v += a * noise(p);
        p = r * p * 2.03 + 11.7;
        a *= 0.5;
    }
    return v;
}

// Thin bright ridges where a warped noise crosses one half: the tendrils
float tendrils(vec2 p, float t, float sharp) {
    vec2 warp = vec2(fbm(p + vec2(t * 0.06, -t * 0.04)), fbm(p + vec2(5.2, 1.3) - t * 0.05));
    float n = fbm(p * 1.4 + warp * 2.4 + t * 0.025);
    float ridge = 1.0 - abs(n * 2.0 - 1.0);
    return pow(clamp(ridge, 0.0, 1.0), sharp);
}

void main() {
    vec4 base = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    bool sky = Params.x > 0.5 ? depth >= 0.999999 : depth <= 0.000001;
    if (!sky) {
        fragColor = base;
        return;
    }
    vec2 ndc = texCoord * 2.0 - 1.0;
    vec3 dir = normalize(Forward.xyz + Right.xyz * ndc.x * Forward.w * Right.w + Up.xyz * ndc.y * Forward.w);
    float t = Up.w;
    float h = dir.y;
    // Project onto a dome overhead so the storm sits over you
    vec2 p = dir.xz / (abs(h) + 0.22) * 1.1;

    float clouds = fbm(p * 0.7 + vec2(t * 0.012, t * 0.007));
    float clouds2 = fbm(p * 1.6 - vec2(t * 0.02, -t * 0.01));
    vec3 col = mix(vec3(0.035, 0.035, 0.045), vec3(0.2, 0.2, 0.23), smoothstep(0.35, 0.85, clouds * 0.7 + clouds2 * 0.4));
    col *= Params.w;

    // Where the storm is active, lit from inside
    float active = smoothstep(0.42, 0.72, fbm(p * 0.32 + vec2(t * 0.015, -t * 0.01)));
    float pulse = 0.65 + 0.35 * sin(t * 2.3 + clouds * 9.0) * sin(t * 5.1 + clouds2 * 7.0);
    float big = tendrils(p * 0.9, t, 22.0);
    float small = tendrils(p * 2.1 + 3.7, t * 1.3, 30.0);
    float bolts = (big + small * 0.55) * active * pulse;
    col += Tint.rgb * active * 0.18 * smoothstep(0.3, 0.8, clouds) * pulse;
    col += Tint.rgb * bolts * 1.6 * Params.z;
    // A soft halo round the brightest tendrils
    col += Tint.rgb * pow(big, 0.35) * active * 0.08 * Params.z;

    // Darker towards and under the horizon
    col *= mix(0.25, 1.0, smoothstep(-0.25, 0.12, h));
    fragColor = vec4(mix(base.rgb, clamp(col, 0.0, 1.0), Params.y), 1.0);
}
