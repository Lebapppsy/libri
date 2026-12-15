/* Where a stretch of real speech (q: n frames) lies in a longer stretch of synthetic speech (r: m frames).
   Subsequence DTW, free start and end in r. The path may not idle: its steps are (1,1), (1,2), (2,1), so the two
   voices keep within twice each other's speed; only silence may be stretched: (1,0) when the q frame is quiet,
   (0,1) when the r frame is quiet. Each step is weighted by the frames it passes; returns the weighted mean cost. */
#include <stdlib.h>
#include <math.h>
#include <float.h>
#define BIG 1e30f
static inline float dist(const float *a, const float *b, int d) { float c = 0; for (int k = 0; k < d; k++) { float x = a[k] - b[k]; c += x * x; } return sqrtf(c); }
double dtw(const float *q, int n, const float *r, int m, int d, const unsigned char *qq, const unsigned char *rq, float quiet_cost, int *out) {
    float *C = malloc(sizeof(float) * 3 * m); unsigned char *bp = malloc((size_t)n * m);
    float *p2 = C, *p1 = C + m, *cur = C + 2 * m;
    for (int i = 0; i < n; i++) {
        const float *a = q + (size_t)i * d;
        for (int j = 0; j < m; j++) {
            float c = dist(a, r + (size_t)j * d, d), best = BIG; unsigned char s = 9;
            if (i == 0) { best = 0; s = 9; c *= 1; }
            else {
                if (j >= 1 && p1[j - 1] + 2 * c < best) { best = p1[j - 1] + 2 * c; s = 0; }
                if (j >= 2 && p1[j - 2] + 3 * c < best) { best = p1[j - 2] + 3 * c; s = 1; }
                if (i >= 2 && j >= 1 && p2[j - 1] + 3 * c < best) { best = p2[j - 1] + 3 * c; s = 2; }
                if (qq[i] && p1[j] + quiet_cost < best) { best = p1[j] + quiet_cost; s = 3; }
            }
            if (i > 0 && j >= 1 && rq[j] && cur[j - 1] + quiet_cost < best) { best = cur[j - 1] + quiet_cost; s = 4; }
            cur[j] = (i == 0 && s == 9) ? c : best; bp[(size_t)i * m + j] = s;
        }
        float *t = p2; p2 = p1; p1 = cur; cur = t;
    }
    int j = 0; float best = FLT_MAX;
    for (int k = 0; k < m; k++) if (p1[k] < best) { best = p1[k]; j = k; }
    int i = n - 1; double w = 0;
    for (int k = 0; k < n; k++) out[k] = -1;
    while (i >= 0 && j >= 0) {
        if (out[i] < 0) out[i] = j;
        unsigned char s = bp[(size_t)i * m + j];
        if (s == 9) { w += 1; break; }
        if (s == 0) { i--; j--; w += 2; } else if (s == 1) { i--; j -= 2; w += 3; }
        else if (s == 2) { out[i - 1] = j; i -= 2; j--; w += 3; } else if (s == 3) { i--; w += 1; } else { j--; w += 1; }
    }
    for (int k = n - 2; k >= 0; k--) if (out[k] < 0) out[k] = out[k + 1];
    free(C); free(bp);
    return best / (w > 0 ? w : 1);
}
