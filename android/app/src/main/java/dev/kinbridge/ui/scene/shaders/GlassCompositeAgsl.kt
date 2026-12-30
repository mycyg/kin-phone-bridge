package dev.kinbridge.ui.scene.shaders

/**
 * What glass does to the place behind it, API 33 and up. Runs as a render effect over the finished
 * scene: panes bend and soften it near their edges, the bead turns it round and splits its colours,
 * and rain, snow and frost settle on both.
 *
 * Every length is in pixels of the layer this runs on, which is smaller than the screen: `uDp` and
 * `uMaxShift` carry the scale. Loops have constant bounds and arrays are only read with a loop index,
 * as AGSL requires.
 */
object GlassCompositeAgsl {
    /** How many panes one frame can hold. The arrays in the shader are declared with this size. */
    const val MAX_PANES: Int = 6

    const val SOURCE: String = """
uniform shader uBackdrop;

uniform float2 uRes;        // size of this layer, px
uniform float uDp;          // px of this layer in one dp
uniform float uMaxShift;    // the most that glass may bend, 36 screen px
uniform float uTime;        // seconds
uniform float4 uPane[6];    // left, top, width, height
uniform float uPaneR[6];    // corner radius
uniform float uPaneCount;
uniform float4 uBead;       // centre x, centre y, radius, open 0..1
uniform float2 uSunDir;     // unit vector from a pane's middle towards the light
uniform float3 uLum;
uniform float3 uSpec;
uniform float3 uSmoke;
uniform float uDay;         // how bright white things are: 1 by day, little at night
uniform float uSoft;        // softening behind panes, dp
uniform float uDrops;
uniform float uMistOn;
uniform float uCap;
uniform float uGlaze;

const float3 LUMA = float3(0.2126, 0.7152, 0.0722);
const float LUMINANCE_CAP = 0.13;
const float BEVEL_DP = 24.0;

float3 toLinear(float3 c) {
    return c * (c * (c * 0.305306011 + 0.682171111) + 0.012522878);
}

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

float3 behind(float2 p) {
    float2 at = clamp(p, float2(0.5), uRes - float2(0.5));
    return toLinear(float3(uBackdrop.eval(at).rgb));
}

// Thirteen looks at the scene in a spiral: soft, without a second pass.
float3 softBehind(float2 p, float radius) {
    float3 sum = behind(p) * 0.16;
    for (int i = 0; i < 12; i++) {
        float k = float(i);
        float a = k * 2.39996;
        float r = radius * sqrt((k + 0.5) / 12.0);
        sum += behind(p + r * float2(cos(a), sin(a))) * 0.07;
    }
    return sum;
}

// Words lie on this glass. Whatever is behind, its luminance stays below LUMINANCE_CAP, and dark
// things keep their own.
float3 capLight(float3 c) {
    float y = max(dot(c, LUMA), 0.0001);
    return c * (LUMINANCE_CAP * (1.0 - exp(-y / LUMINANCE_CAP)) / y);
}

float2 limited(float2 shift) {
    return shift * min(1.0, min(36.0, uMaxShift) / max(length(shift), 0.001));
}

float paneDistance(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - r;
}

float2 paneNormal(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    float2 side = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    float2 corner = max(q, float2(0.0));
    if (corner.x + corner.y > 0.001) {
        return side * normalize(corner);
    }
    return q.x > q.y ? float2(side.x, 0.0) : float2(0.0, side.y);
}

// Water on the glass: xy is how far it bends the view, z how much it shines.
float3 water(float2 p) {
    // Drops that sit, grow dull and are gone.
    float cell = 15.0 * uDp;
    float2 g = p / cell;
    float2 id = floor(g);
    float seed = hash21(id);
    float2 middle = float2(hash21(id + float2(1.3)), hash21(id + float2(7.9))) * 0.5 + float2(0.25);
    float2 q = fract(g) - middle;
    float r = 0.06 + 0.15 * seed;
    float age = fract(uTime * 0.07 + seed * 9.0);
    float there = step(1.0 - uDrops, hash21(id + float2(4.4))) * (1.0 - smoothstep(0.6, 1.0, age));
    float body = there * (1.0 - smoothstep(r * 0.75, r, length(q)));
    float3 sum = float3(-q * 2.0 * cell * body, 0.0);
    sum.z = body * smoothstep(0.1, 1.0, dot(q, uSunDir) / r);

    // Drops that run, each leaving a thin wet line above it.
    float lane = p.x / (24.0 * uDp);
    float id2 = floor(lane);
    float seed2 = hash21(float2(id2, 3.1));
    float head = fract(uTime * (0.05 + 0.09 * seed2) + seed2 * 7.0) * 1.3 - 0.15;
    float across = fract(lane) - 0.5 - 0.20 * sin(p.y / (42.0 * uDp) + seed2 * 20.0);
    float above = head - p.y / uRes.y;
    float trail = step(0.0, above) * (1.0 - smoothstep(0.0, 0.16, above));
    float run = step(1.0 - 0.7 * uDrops, seed2) * trail * (1.0 - smoothstep(0.02, 0.08, abs(across)));
    sum.x -= across * 60.0 * uDp * run;
    sum.z += 0.30 * run;
    return sum;
}

float3 paneLight(float2 frag, float2 p, float2 b, float r, float d) {
    float bevel = BEVEL_DP * uDp;
    float edge = clamp(1.0 + d / bevel, 0.0, 1.0);      // 1 at the lip, 0 past the bevel
    float2 n = paneNormal(p, b, r);
    float2 shift = -n * edge * edge * bevel * 0.90;

    float3 wet = float3(0.0);
    if (uDrops > 0.001) {
        wet = water(frag);
        shift += wet.xy;
    }
    float3 c = softBehind(frag + limited(shift), uSoft * uDp * (1.0 - 0.6 * wet.z));

    if (uMistOn > 0.001) {
        float bank = valueNoise(p / (70.0 * uDp) + float2(uTime * 0.02, 0.0));
        c = mix(c, float3(dot(c, LUMA)) * 1.05 + float3(0.012) * uDay, uMistOn * (0.25 + 0.35 * bank));
    }
    if (uGlaze > 0.001) {
        // Frost grows in from the edges in needles.
        float needles = valueNoise(p / (5.0 * uDp)) * 0.6 + valueNoise(p / (1.7 * uDp)) * 0.4;
        float grown = smoothstep(0.30, 1.0, edge + needles * 0.45 - 0.20);
        c = mix(c, float3(0.30, 0.35, 0.42) * uDay, uGlaze * grown * 0.60);
    }

    // The light along the lip, on the side of the sun, with a faint answer pixelsite.
    float lip = smoothstep(-2.0 * uDp, -0.3 * uDp, d);
    float facing = dot(n, uSunDir);
    c += uSpec * lip * (0.03 + 0.20 * pow(max(facing, 0.0), 2.0));
    c += uLum * lip * 0.09 * max(-facing, 0.0);
    c += uSpec * wet.z * 0.10 * (0.25 + 0.75 * uDay);
    return capLight(c);
}

// Snow lying along the top of a pane. Returns how much of the pixel it covers.
float snowCap(float2 frag, float2 p, float2 b, float r) {
    float level = max(b.x - r, 0.0);
    float dx = max(abs(p.x) - level, 0.0);
    float above = r - b.y - sqrt(max(0.0, r * r - dx * dx)) - p.y;
    float ends = 1.0 - smoothstep(level, level + 0.75 * r + 0.5, abs(p.x));
    float height = (2.5 + 7.0 * valueNoise(float2(frag.x / (17.0 * uDp), 2.0))) * uCap * uDp * ends;
    float top = 1.0 - smoothstep(max(height - 1.2 * uDp, 0.0), height + 0.001, above);
    return top * smoothstep(-1.5 * uDp, 0.0, above) * step(0.001, ends);
}

float3 beadLight(float2 frag, float2 p, float r, float opened) {
    float dist = length(p);
    float k = clamp(dist / r, 0.0, 1.0);
    float2 n = p / max(dist, 0.001);

    // A ball bends the view hardest at its edge, and blue a little more than red.
    float2 shift = limited(-n * k * k * k * r * 0.80);
    float3 c;
    c.r = behind(frag + shift * 0.92).r;
    c.g = behind(frag + shift * 0.96).g;
    c.b = behind(frag + shift).b;

    // The smoked heart, where words may stand.
    float heart = 1.0 - smoothstep(0.35, 0.94, k);
    c = capLight(mix(c, uSmoke, 0.72 * heart));

    // Light gathers in the lower half and fills it as the bead opens.
    float crescent = smoothstep(0.86, 1.22, length(p + float2(0.0, 0.26 * r)) / r);
    crescent *= smoothstep(-0.05, 0.75, p.y / r);
    c += uLum * crescent * (0.08 + 0.62 * opened);

    float lip = smoothstep(0.93, 0.995, k);
    float facing = dot(n, uSunDir);
    c += uSpec * lip * (0.05 + 0.75 * pow(max(facing, 0.0), 3.0));
    c += uLum * lip * 0.24 * pow(max(-facing, 0.0), 2.0);

    if (uGlaze > 0.001) {
        float needles = valueNoise(p / (2.4 * uDp));
        c = mix(c, float3(0.32, 0.37, 0.44) * uDay, uGlaze * 0.5 * smoothstep(0.80, 1.05, k + needles * 0.18));
    }
    return c;
}

half4 main(float2 fragCoord) {
    float3 c = behind(fragCoord);

    // The pane this pixel is in, or the nearest one.
    float best = 100000.0;
    float2 p = float2(0.0);
    float2 b = float2(1.0);
    float r = 0.0;
    for (int i = 0; i < 6; i++) {
        if (float(i) < uPaneCount) {
            float4 pane = uPane[i];
            float2 halfSize = pane.zw * 0.5;
            float2 fromMiddle = fragCoord - pane.xy - halfSize;
            float radius = min(uPaneR[i], min(halfSize.x, halfSize.y));
            float d = paneDistance(fromMiddle, halfSize, radius);
            if (d < best) {
                best = d;
                p = fromMiddle;
                b = halfSize;
                r = radius;
            }
        }
    }
    if (best < 0.5) {
        c = mix(c, paneLight(fragCoord, p, b, r, min(best, 0.0)), clamp(0.5 - best, 0.0, 1.0));
    }
    if (uCap > 0.001 && best < 24.0 * uDp) {
        c = mix(c, float3(0.70, 0.76, 0.86) * uDay, snowCap(fragCoord, p, b, r) * 0.94);
    }

    if (uBead.z > 0.5) {
        float2 fromMiddle = fragCoord - uBead.xy;
        float dist = length(fromMiddle);
        if (dist < uBead.z + 0.5) {
            float3 bead = beadLight(fragCoord, fromMiddle, uBead.z, clamp(uBead.w, 0.0, 1.0));
            c = mix(c, bead, clamp(uBead.z + 0.5 - dist, 0.0, 1.0));
        }
        if (uCap > 0.001 && fromMiddle.y < 0.0) {
            float snow = snowCap(fragCoord, fromMiddle, float2(uBead.z), uBead.z);
            c = mix(c, float3(0.70, 0.76, 0.86) * uDay, snow);
        }
    }
    return half4(half3(clamp(toEncoded(c), float3(0.0), float3(1.0))), 1.0);
}
"""
}
