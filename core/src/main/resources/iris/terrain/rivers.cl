// Local coordinates and tolerances match rivers.metal. Widths and distances
// close to a decision boundary are resolved with the original Java doubles.
#pragma OPENCL FP_CONTRACT OFF
#define MARGIN 0.016f

typedef struct {
    float distance, wet, edge;
    int steep;
} RiverPoint;

inline RiverPoint projectRiver(global const float *s, float2 pos) {
    float2 d = pos - vload2(0, s);
    float2 v = vload2(1, s);
    float len2 = dot(v, v);
    float t = len2 > 0 ? clamp(dot(d, v) / len2, 0.0f, 1.0f) : 0;
    float distance = length(d - v * t);
    float slope = fmax(fabs(s[5]), fabs(s[7]));
    return (RiverPoint){distance, s[4] + t * s[5], distance - (s[6] + t * s[7]),
                        slope * slope > len2 || (len2 < 1e-8f && slope != 0)};
}

inline void retainCandidate(float *best, uint *mask, float value, uint bit) {
    if (value < *best - 2 * MARGIN) *mask = 0;
    if (value <= *best + 2 * MARGIN) *mask |= bit;
    *best = fmin(*best, value);
}

// One work item per sample and run. All segments of a run belong to the same stretch.
kernel void irisBanks(global const float *data, global uint *out, uint2 config) {
    uint i = get_global_id(0);
    uint samples = config.x, runs = config.y;
    uint sampleIndex = i % samples, run = i / samples;
    float2 pos = vload2(sampleIndex, data);
    global const float *header = data + 2 * samples;
    uint first = (uint)header[2 * run], end = (uint)header[2 * run + 1];
    global const float *segments = header + 2 * runs;
    float wet = INFINITY, dry = INFINITY, contour = INFINITY, edge = INFINITY;
    uint waters = 0, banks = 0, contours = 0, edges = 0, uncertain = 0;
    for (uint j = first; j < end; ++j) {
        global const float *s = segments + 9 * j;
        RiverPoint p = projectRiver(s, pos);
        uint bit = 1u << (j - first);
        if (p.steep || fabs(p.distance - p.wet) <= MARGIN || fabs(p.edge - s[8]) <= MARGIN) {
            uncertain |= bit;
            continue;
        }
        if (p.distance < p.wet) retainCandidate(&wet, &waters, p.distance, bit);
        else if (p.edge < s[8]) retainCandidate(&dry, &banks, p.distance, bit);
        if (p.edge < s[8]) retainCandidate(&contour, &contours, p.distance, bit);
        if (p.edge <= fmax(32.0f, s[8]) + MARGIN) retainCandidate(&edge, &edges, p.edge, bit);
    }
    out[sampleIndex * runs + run] = waters | banks | contours | edges | uncertain;
}

// No subgroup size requirement. Each work item owns one water column.
// Within a reach, keep all contenders since the last unambiguous improvement.
// Discard a provisional overflow only if a later segment beats all of them.
kernel void irisChannels(global const float *data, global int *out, uint2 config) {
    uint i = get_global_id(0), width = config.x;
    uint x = i % (4 * width), z = i / (4 * width);
    uint cell = (z / 4) * width + x / 4;
    uint entry = (uint)data[cell], end = (uint)data[cell + 1];
    global const float *segments = data + config.y;
    uint4 choices = 0;
    uint used = 0;
    while (entry < end) {
        float id = segments[9 * (uint)data[entry] + 8];
        float nearest = INFINITY;
        uint4 prior = choices;
        uint start = used;
        do {
            uint index = (uint)data[entry++];
            global const float *s = segments + 9 * index;
            RiverPoint p = projectRiver(s, (float2)(x, z));
            // An uncertain wet test cannot rule out a more distant wet segment.
            if (p.steep || fabs(p.distance - p.wet) <= MARGIN) {
                out[4 * i] = -1;
                return;
            }
            if (p.distance < p.wet && p.distance <= nearest + 0.008f) {
                if (p.distance < nearest - 0.008f) {
                    choices = prior;
                    used = start;
                }
                nearest = fmin(nearest, p.distance);
                if (used < 12) choices[used / 3] |= (index + 1) << (10 * (used % 3));
                used++;
            }
        } while (entry < end && segments[9 * (uint)data[entry] + 8] == id);
        if (used > 12) {
            out[4 * i] = -1;
            return;
        }
    }
    vstore4(choices, i, (global uint *)out);
}
