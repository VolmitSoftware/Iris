#include <metal_stdlib>
using namespace metal;

// Inputs are relative to the survey origin. The host sends the original
// segment direction, never a difference between rounded local endpoints.
// For offsets up to 2048 and directions up to 512, allow 0.004 blocks for
// projection error and four times that for interpolated widths. A very
// short segment with a steep width gradient is always checked in Java.
constant float margin = 0.016f;

struct RiverPoint {
    float distance;
    float wet;
    float edge;
    bool steep;
};

inline RiverPoint riverPoint(device const float *s, float2 pos) {
    float2 offset = pos - float2(s[0], s[1]);
    float2 delta = float2(s[2], s[3]);
    float len2 = dot(delta, delta);
    float t = len2 > 0 ? clamp(dot(offset, delta) / len2, 0.0f, 1.0f) : 0;
    float distance = length(offset - delta * t);
    float slope = max(abs(s[5]), abs(s[7]));
    return { distance, s[4] + t * s[5], distance - (s[6] + t * s[7]),
             slope * slope > len2 || (len2 < 1e-8f && slope != 0) };
}

// Retain every possible winner in an interval, including shared endpoints.
// The CPU will project the remaining contenders in double precision.
inline void retainCandidate(thread float &best, thread uint &mask, float value, uint bit) {
    if (value < best - 2 * margin) mask = 0;
    if (value <= best + 2 * margin) mask |= bit;
    best = min(best, value);
}

// One lane per (sample, run). Lanes in a SIMD group visit the same segments.
// A run belongs to exactly one stretch and therefore one reach.
kernel void irisBanks(device const float *data [[buffer(0)]],
                      device uint *out [[buffer(1)]],
                      constant uint2 &config [[buffer(2)]],
                      uint i [[thread_position_in_grid]]) {
    uint samples = config.x, runs = config.y;
    uint sampleIndex = i % samples, run = i / samples;
    float2 pos(data[2 * sampleIndex], data[2 * sampleIndex + 1]);
    device const float *header = data + 2 * samples;
    uint first = uint(header[2 * run]), end = uint(header[2 * run + 1]);
    device const float *segments = header + 2 * runs;
    float wet = INFINITY, dry = INFINITY, contour = INFINITY, edge = INFINITY;
    uint waters = 0, banks = 0, contours = 0, edges = 0, uncertain = 0;
    for (uint j = first; j < end; ++j) {
        device const float *s = segments + 9 * j;
        RiverPoint p = riverPoint(s, pos);
        uint bit = 1u << (j - first);
        if (p.steep || abs(p.distance - p.wet) <= margin || abs(p.edge - s[8]) <= margin) {
            uncertain |= bit;
            continue;
        }
        if (p.distance < p.wet) retainCandidate(wet, waters, p.distance, bit);
        else if (p.edge < s[8]) retainCandidate(dry, banks, p.distance, bit);
        if (p.edge < s[8]) retainCandidate(contour, contours, p.distance, bit);
        if (p.edge <= max(32.0f, s[8]) + margin) retainCandidate(edge, edges, p.edge, bit);
    }
    out[sampleIndex * runs + run] = waters | banks | contours | edges | uncertain;
}

// A SIMD group owns one halo column. Adjacent lanes project consecutive
// segments. Only wet candidates of the same reach compete. Keep a second
// contender at joints so Java can break ties at full precision.
kernel void irisChannels(device const float *data [[buffer(0)]],
                         device int *out [[buffer(1)]],
                         constant uint2 &config [[buffer(2)]],
                         uint tid [[thread_position_in_grid]],
                         ushort lane [[thread_index_in_simdgroup]]) {
    uint i = tid / 32, width = config.x;
    uint x = i % (4 * width), z = i / (4 * width);
    uint cell = (z / 4) * width + x / 4;
    uint entry = uint(data[cell]), end = uint(data[cell + 1]);
    device const float *segments = data + config.y;
    uint4 choices = 0;
    uint used = 0;
    while (entry < end) {
        uint id = uint(segments[9 * uint(data[entry]) + 8]);
        float best = INFINITY, second = INFINITY, uncertain = INFINITY;
        uint winner = 0, possible = 0;
        float more = INFINITY;
        do {
            uint item = entry + lane;
            uint index = item < end ? uint(data[item]) : 0;
            device const float *s = segments + 9 * index;
            uint stop = simd_min(item < end && uint(s[8]) != id ? item : end);
            if (item < stop) {
                RiverPoint p = riverPoint(s, float2(x,z));
                if (p.steep || abs(p.distance - p.wet) <= margin) {
                    if (p.distance < uncertain) {
                        more = uncertain;
                        uncertain = p.distance;
                        possible = index + 1;
                    } else more = min(more, p.distance);
                } else if (p.distance < p.wet) {
                    if (p.distance < best) {
                        second = best;
                        best = p.distance;
                        winner = index + 1;
                    } else second = min(p.distance, second);
                }
            }
            entry = min(entry + 32, stop);
            if (stop < end) break;
        } while (entry < end);
        float nearest = simd_min(best);
        float doubt = simd_min(min(second, more));
        bool keep = winner != 0 && best <= nearest + 0.008f;
        bool check = possible != 0 && uncertain <= nearest + 0.008f;
        uint count = uint(keep) + uint(check);
        uint n = simd_sum(count);
        // An unresolved runner-up in one lane, or more than twelve candidates,
        // requests a scalar lookup. Never truncate a list of overlapping rivers.
        if ((isfinite(doubt) && doubt <= nearest + 0.008f) || used + n > 12) {
            if (lane == 0) out[4 * i] = -1;
            return;
        }
        uint slot = used + simd_prefix_exclusive_sum(count);
        if (keep) {
            choices[slot / 3] |= winner << (10 * (slot % 3));
            slot++;
        }
        if (check) choices[slot / 3] |= possible << (10 * (slot % 3));
        used += n;
    }
    for (uint word = 0; word < 4; word++) {
        uint packed = simd_or(choices[word]);
        if (lane == 0) out[4 * i + word] = int(packed);
    }
}
