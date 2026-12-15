"""The numbers a Kotlin port of the features and the laying-over must give, on a sound made in code (no book, no file).

  python3 port_check.py

The sound is a row of "syllables": syllable k is a tone of f = 150 + 37 * ((7 k) mod 23) Hz with its second and third
harmonics at half and a quarter of its strength, lasting d = 0.12 + 0.02 * ((5 k) mod 7) seconds divided by the
tempo, shaped by sin(pi * i / n) over its n = round(16000 d) samples, sample i = rint(6000 * shape * (sin(w i) +
0.5 sin(2 w i) + 0.25 sin(3 w i))) with w = 2 pi f / 16000; after it 0.04 s of silence divided by the tempo, and after
every ninth syllable (k mod 9 = 8) 0.4 s more. All sums in 64-bit floats, samples 16-bit.
THE READING is syllables 0 to 199 at tempo 1. THE WINDOW is syllables 60 to 139 at tempo 1.15.
THE OTHER WINDOW is not in the reading: syllables 60 to 139 at tempo 1.15 with f = 150 + 37 * ((11 k + 5) mod 23) and
d = 0.12 + 0.02 * ((3 k) mod 7). (These are tones, not speech: their fits are far from a narrator's 2.2 to 3.2.)
The port passes when its numbers match the ones this prints: the fit to within 0.02, the three places to within 2
frames, the other window's fit to within 0.02, the nine numbers of frame 60 to within 0.02."""
import os, sys
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from voice import mfcc, lay
def sound(k0, k1, tempo, other=False):
    out = []
    for k in range(k0, k1):
        f = 150 + 37 * (((11 * k + 5) if other else (7 * k)) % 23); n = int(round(16000 * (0.12 + 0.02 * (((3 if other else 5) * k) % 7)) / tempo)); i = np.arange(n, dtype=np.float64); w = 2 * np.pi * f / 16000
        out.append(np.rint(6000 * np.sin(np.pi * i / n) * (np.sin(w * i) + 0.5 * np.sin(2 * w * i) + 0.25 * np.sin(3 * w * i))))
        out.append(np.zeros(int(round(16000 * (0.04 + (0.4 if k % 9 == 8 else 0.0)) / tempo))))
    return np.concatenate(out).astype(np.int16)
if __name__ == '__main__':
    a = sound(0, 200, 1.0); q = sound(60, 140, 1.15); R = mfcc(a); Q = mfcc(q); path, fit = lay(Q, R)
    print('the reading: %d samples, %d frames; the window: %d samples, %d frames' % (len(a), len(R), len(q), len(Q)))
    print('fit %.3f; the window\'s first, middle and last frame lie at frames %d, %d, %d of the reading' % (fit, path[0], path[len(path) // 2], path[-1]))
    print('the reading\'s frame 60 (before each stretch is normalized): ' + ' '.join('%.3f' % v for v in R[60]))
    far = sound(60, 140, 1.15, other=True); print('THE OTHER WINDOW: fit %.3f' % lay(mfcc(far), R)[1])
