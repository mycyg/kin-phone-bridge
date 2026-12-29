package dev.kinbridge.ui.scene.shaders

/** API 33 fallback. Positions and BitmapShader coordinates are both top-down. */
object ScenePlateAgsl {
    const val SOURCE: String = """
uniform shader uPA;
uniform shader uPB;
uniform shader uPC;
uniform shader uPS;
uniform shader uPD;
uniform shader uPM;
uniform shader uPL;
uniform float3 uPW;
uniform float3 uLight;
uniform float uFly;
uniform float uHail;
uniform float uDust;
uniform float uRays;

uniform float2 uRes;        // size of this layer, px
uniform float2 uPlate;      // size of the plates, px
uniform float uAim;         // where a tall screen looks, part of the plate width
uniform float uTime;        // seconds
uniform float3 uZen;        // sky overhead
uniform float3 uHor;        // sky at the horizon
uniform float3 uSunC;       // direct light
uniform float3 uAmb;        // light from the open sky
uniform float3 uGlow;       // light from behind
uniform float2 uSun;        // 0..1, y down
uniform float4 uMoon;       // x, y, lit part 0..1, lean in radians
uniform float uMoonUp;
uniform float uExpo;
uniform float uSat;
uniform float uNight;
uniform float uNightTint;
uniform float uStars;
uniform float uLamp;
uniform float uHaze;
uniform float uFogK;
uniform float uCloud;
uniform float uMist;
uniform float uRaining;
uniform float uSnowing;
uniform float uSnowOn;
uniform float uWind;
uniform float uBolt;

const float3 LUMA = float3(0.2126, 0.7152, 0.0722);
float3 sq(float3 x) { return x * x; }

float3 toEncoded(float3 c) {
    return max(1.055 * pow(max(c, float3(0.0)), float3(0.416666667)) - 0.055, float3(0.0));
}

float hash21(float2 p) {
    float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
    q += dot(q, q.yzx + float3(33.33));
    return fract((q.x + q.y) * q.z);
}

float valueNoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (float2(3.0) - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + float2(1.0, 0.0));
    float c = hash21(i + float2(0.0, 1.0));
    float d = hash21(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float cloudNoise(float2 start) {
    float2 p = start;
    float sum = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 4; i++) {
        sum += amp * valueNoise(p);
        p = p * 2.03 + float2(17.1, 9.2);
        amp *= 0.5;
    }
    return sum;
}

// The plate covers the screen; in portrait it is slid sideways by uAim as far as its edge allows.
float2 plateCoord(float2 frag) {
    float cover = max(uRes.x / uPlate.x, uRes.y / uPlate.y);
    float2 seen = min(uRes / (uPlate * cover), float2(1.0));
    float portrait = clamp((1.25 - uRes.x / uRes.y) / 0.55, 0.0, 1.0);
    float room = 0.5 * (1.0 - seen.x);
    float2 middle = float2(0.5 + clamp(uAim * portrait, -room, room), 0.5);
    float2 at = (middle + (frag / uRes - float2(0.5)) * seen) * uPlate;
    at = 0.5 * uPlate + (at - 0.5 * uPlate) * 0.994;
    return clamp(at, float2(0.5), uPlate - float2(0.5));
}

float3 starLight(float2 uv, float aspect) {
    float2 g = float2(uv.x * aspect, uv.y) * 110.0;
    float2 id = floor(g);
    float seed = hash21(id);
    float2 at = float2(hash21(id + float2(3.7)), hash21(id + float2(8.1))) * 0.6 + float2(0.2);
    float d = length(fract(g) - at);
    float twinkle = 0.75 + 0.25 * sin(uTime * (0.6 + 1.7 * seed) + seed * 40.0);
    float star = step(0.965, seed) * (1.0 - smoothstep(0.02, 0.13, d)) * twinkle;
    return float3(0.72, 0.80, 1.0) * star;
}

float3 withMoon(float3 sky, float2 uv, float aspect) {
    float2 m = (uv - uMoon.xy) * float2(aspect, 1.0) / 0.024;
    float r = length(m);
    float disc = 1.0 - smoothstep(0.92, 1.02, r);
    float2 lit = float2(-sin(uMoon.w), -cos(uMoon.w));
    float along = dot(m, lit);
    float across = dot(m, float2(-lit.y, lit.x));
    float shadowEdge = (1.0 - 2.0 * uMoon.z) * sqrt(max(1.0 - across * across, 0.0));
    float day = smoothstep(shadowEdge - 0.07, shadowEdge + 0.07, along);
    float3 face = float3(0.92, 0.94, 1.0) * (0.80 + 0.20 * valueNoise(m * 2.6 + float2(5.0)));
    float3 halo = float3(0.62, 0.74, 1.02) * exp(-r * 0.42) * 0.11 * uMoon.z;
    float brightness = mix(0.10, 0.62, uNight);
    float3 dark = sky + face * 0.006 * uNight;
    float3 moon = mix(dark, sky + face * brightness, day);
    return mix(sky + halo * uNight * uMoonUp, moon, disc * uMoonUp);
}

float3 skyAt(float2 uv, float aspect) {
    float h = clamp(uv.y / 0.62, 0.0, 1.0);
    float3 c = mix(uZen, uHor, pow(h, 1.5));
    float r = length((uv - uSun) * float2(aspect, 1.0));
    c += uGlow * uSunC * (0.055 * exp(-r * 5.0) + 0.016 * exp(-r * 1.8)) * (1.0 - uNight);
    if (uStars > 0.001) {
        c += starLight(uv, aspect) * uStars * 0.55 * (1.0 - h * 0.85);
    }
    if (uMoonUp > 0.001) {
        c = withMoon(c, uv, aspect);
    }
    float2 at = float2(uv.x * aspect * 1.6 + uTime * 0.0035 * uWind, uv.y * 3.4);
    float n = cloudNoise(at) + 0.25;
    float cover = smoothstep(1.02 - 0.90 * uCloud, 1.25 - 0.75 * uCloud, n);
    float3 cloud = mix(uHor, uZen, 0.35) * (0.94 + 0.26 * n) + uSunC * 0.018;
    return mix(c, cloud, cover * 0.74);
}

// How much of this pixel is covered by a falling flake.
float flakes(float2 uv, float aspect) {
    float sum = 0.0;
    for (int i = 0; i < 3; i++) {
        float k = float(i);
        float2 p = float2(uv.x * aspect, uv.y) * (9.0 + 7.0 * k);
        p.y -= uTime * (0.95 + 0.35 * k);
        p.x -= uTime * 0.22 * uWind + 0.35 * sin(uTime * 0.5 + k * 2.1 + p.y * 0.35);
        float2 id = floor(p);
        float seed = hash21(id + float2(31.7 * k));
        float2 off = (float2(seed, hash21(id + float2(5.3 + k))) - float2(0.5)) * 0.6;
        float r = 0.05 + 0.07 * seed;
        float d = length(fract(p) - float2(0.5) - off);
        float there = step(1.0 - 0.80 * uSnowing, hash21(id + float2(11.9 + k)));
        sum += there * (1.0 - smoothstep(r * 0.3, r, d)) * (0.90 - 0.22 * k);
    }
    return min(sum, 1.0);
}

float rainStreaks(float2 uv, float aspect) {
    float sum = 0.0;
    for (int i = 0; i < 2; i++) {
        float k = float(i);
        float2 p = float2(uv.x * aspect + uv.y * 0.05 * uWind, uv.y);
        p *= float2(70.0 + 45.0 * k, 3.2 + 1.4 * k);
        float column = floor(p.x);
        float seed = hash21(float2(column, 7.0 + k));
        p.y -= uTime * (5.5 + 2.5 * seed) + seed * 19.0;
        float there = step(1.0 - 0.75 * uRaining, hash21(float2(column, floor(p.y))));
        float thin = 1.0 - smoothstep(0.05, 0.40, abs(fract(p.x) - 0.5));
        float fall = fract(p.y);
        sum += there * thin * smoothstep(0.0, 0.7, fall) * (1.0 - smoothstep(0.85, 1.0, fall));
    }
    return min(sum, 1.0);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / uRes;
    float aspect = uRes.x / uRes.y;
    float2 at = plateCoord(fragCoord);

    float2 band = float2(0.0, uPlate.y);
    float sway = float(uPD.eval(at + band).r);
    at += sway * uWind * float2(1.8 * sin(uTime + at.y * 0.02), 0.45 * cos(uTime + at.x * 0.01));
    at = clamp(at, float2(0.5), uPlate - float2(0.5));
    float rp = float(uPD.eval(at).r);
    float al = float(uPD.eval(at + 2.0 * band).r);
    float d = exp2(8.0 * min(rp / max(al, 0.02), 1.0));
    float ia = 1.0 / max(al, 0.06);
    float3 lit = sq(float3(uPA.eval(at).rgb)) * (3.0 * uPW.x)
               + sq(float3(uPB.eval(at).rgb)) * (2.0 * uPW.y)
               + sq(float3(uPC.eval(at).rgb)) * (3.0 * uPW.z);
    float3 land = (lit * uSunC * uLight.x + sq(float3(uPS.eval(at).rgb)) * uAmb * uLight.y) * ia;
    float3 sky = skyAt(uv, aspect);
    float mi = float(uPM.eval(at).r);
    land += mix(uHor, uZen, abs(uv.y - 0.5)) * mi * mi * ia;
    land += sq(float3(uPL.eval(at).rgb)) * 4.0 * uLamp * float3(1.55, 0.80, 0.30) * ia;
    float3 white = uAmb * 2.2 + uSunC * 0.3 + uHor * 0.5;
    land = mix(land, white, uSnowOn * smoothstep(0.3, 0.9, uv.y) * (1.0 - 0.6 * sway));
    float3 air = mix(uHor, uZen, 0.25);
    float fog = 1.0 - exp(-max(d - uLight.z, 0.0) * uFogK - 0.5 * uHaze);
    float3 c = mix(sky, mix(land, air, fog), al);
    float2 ray = (uv - uSun) * float2(aspect, 1.0);
    float shaft = valueNoise(normalize(ray + float2(0.0001)) * 8.0 + float2(uTime * 0.05));
    c += uSunC * uRays * shaft * exp(-length(ray) * 3.0) * (1.0 - 0.8 * al);
    if (uDust > 0.0) {
        float sand = cloudNoise(float2(uv.x * 4.0 - uTime * uWind, uv.y * 11.0));
        c = mix(c, air * float3(1.25, 0.93, 0.55), uDust * (0.2 + 0.65 * sand));
    }
    if (uHail > 0.0) {
        float2 pellet = float2((uv.x + uv.y * 0.1) * aspect * 30.0, uv.y * 19.0 - uTime * 6.0);
        float hit = step(0.8, hash21(floor(pellet))) * (1.0 - smoothstep(0.07, 0.17, length(fract(pellet) - 0.5)));
        c = mix(c, white, uHail * hit);
    }
    if (uFly > 0.0) {
        float2 cell = uv * float2(aspect, 1.0) * 11.0 + 0.42 * float2(sin(uTime * 0.4), cos(uTime * 0.35));
        float seed = hash21(floor(cell));
        float glow = exp(-length(fract(cell) - 0.5) * 18.0) * (0.5 + 0.5 * sin(uTime + 104.0 * seed));
        c += float3(0.78, 1.0, 0.22) * uFly * glow * step(0.7, seed) * smoothstep(0.25, 0.65, uv.y);
    }

    // Mist lies low and drifts.
    if (uMist > 0.001) {
        float drift = cloudNoise(float2(uv.x * aspect * 2.2 - uTime * 0.012 * uWind, uv.y * 4.0));
        float low = smoothstep(0.30, 0.95, uv.y);
        c = mix(c, air * 1.04, clamp(uMist * low * (0.25 + 0.75 * drift), 0.0, 0.85));
    }
    if (uRaining > 0.001) {
        c += (uAmb * 0.55 + air * 0.20) * rainStreaks(uv, aspect) * 0.30;
    }
    if (uSnowing > 0.001) {
        c = mix(c, uAmb * 2.4 + uSunC * 0.10, flakes(uv, aspect) * 0.75);
    }
    // Distant lightning: slow to come, soft, and never a strobe.
    if (uBolt > 0.001) {
        float beat = max(sin(uTime * 0.90) * sin(uTime * 0.37 + 1.7), 0.0);
        c += float3(0.62, 0.70, 1.0) * uBolt * pow(beat, 24.0) * 0.22 * (1.0 - 0.6 * uv.y);
    }

    c *= uExpo;
    float grey = dot(c, LUMA);
    c = mix(c, grey * float3(0.62, 0.80, 1.22), 0.55 * uNight * uNightTint);
    c = max(mix(float3(dot(c, LUMA)), c, uSat), float3(0.0));
    c = float3(1.0) - exp(-c * 1.35);

    // A grain finer than one step of 8 bits keeps the sky free of bands.
    float grain = (hash21(fragCoord + float2(fract(uTime) * 61.0)) - 0.5) / 255.0;
    return half4(half3(clamp(toEncoded(c) + float3(grain), float3(0.0), float3(1.0))), 1.0);
}
"""
}
