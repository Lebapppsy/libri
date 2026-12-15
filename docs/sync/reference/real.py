"""The phone's-own-voice method tried on a real audiobook and its book, with no true timings to check against.
It checks itself three ways and cuts short clips for a person to check by ear.

  python3 real.py --book book.epub --audio part1.mp3 part2.mp3 --lang en-us --out out/mybook

Needs: python3 with numpy, `pip install espeakng-loader`, ffmpeg on the path, and `gcc -O3 -shared -fPIC -o libdtw.so dtw.c`
run once in this folder. Nothing here is part of the app: espeak-ng stands in for the phone's voice.

What it does: reads the whole book with the synthetic voice once (kept in --out); picks moments spread through the
audiobook; for each, lays the 30 s of sound round it over the reading (near where it should be first, then wider,
then the whole book) and believes the place only when the fit is under the bar.
The three checks: ORDER (within one audio file, later moments must land later in the book, at a steady pace);
CONTROL (the same sound laid over a far-off part of the book must be refused); and CLIPS (8 s of sound cut from where
the method says a sentence begins, with the sentence written beside it, for the ear)."""
import argparse, os, re, sys, json, time, zipfile, subprocess, wave, posixpath
from html.parser import HTMLParser
from urllib.parse import unquote
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from voice import speak, resample, mfcc, lay, RATE
from phone_search import front_of
FPS = 50; BLOCK = 20 * 60 * FPS; OVER = 60 * FPS
PACE = 0.8      # seconds of synthetic reading to a second of a narrator, until two places in a file are known
# ---------- the book's text
class Strip(HTMLParser):
    BLOCKS = {'p', 'div', 'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'li', 'br', 'blockquote', 'tr', 'section', 'dt', 'dd', 'figcaption', 'title'}
    NOTES = {'footnote', 'footnotes', 'endnote', 'endnotes', 'rearnote', 'rearnotes', 'note', 'notes', 'noteref',
             'doc-footnote', 'doc-endnote', 'doc-endnotes', 'doc-noteref'}
    def __init__(self): super().__init__(); self.out = []; self.skip = 0; self.note = None; self.depth = 0
    def handle_starttag(self, t, a):
        if self.note is not None:
            if t == self.note: self.depth += 1
            return
        kinds = set()
        for k, v in a:
            if k in ('epub:type', 'role') and v: kinds |= set(v.split())
        if kinds & self.NOTES: self.note = t; self.depth = 1; return
        if t in ('script', 'style', 'head'): self.skip += 1
        if t in self.BLOCKS: self.out.append('\n')
    def handle_startendtag(self, t, a):
        if self.note is None and t in self.BLOCKS: self.out.append('\n')
    def handle_endtag(self, t):
        if self.note is not None:
            if t == self.note:
                self.depth -= 1
                if self.depth == 0: self.note = None
            return
        if t in ('script', 'style', 'head'): self.skip = max(0, self.skip - 1)
        if t in self.BLOCKS: self.out.append('\n')
    def handle_data(self, d):
        if not self.skip and self.note is None: self.out.append(d)
def sentences_of(html):
    s = Strip(); s.feed(html); out = []
    for para in ''.join(s.out).split('\n'):
        para = ' '.join(para.split())
        if not any(c.isalpha() for c in para): continue
        out += [x for x in re.split(r'(?<=[.!?;:…])["\'”’)\]]*\s+', para) if any(c.isalpha() for c in x)]
    return out
def read_book(path):
    """The book's sentences in reading order. An .epub, or a folder holding an unzipped one, or a .txt."""
    return [s for section in read_sections(path) for s in section]
def read_sections(path):
    """The book's sentences by section (each file of its spine, as the phone takes a chapter of its file), in order."""
    if path.endswith('.txt'): return [sentences_of('<p>' + open(path, encoding='utf-8').read().replace('\n\n', '</p><p>') + '</p>')]
    if os.path.isdir(path):
        get = lambda n: open(os.path.join(path, n), 'rb').read()
    else:
        z = zipfile.ZipFile(path); get = lambda n: z.read(n)
    opf_path = re.search(r'full-path="([^"]+)"', get('META-INF/container.xml').decode('utf-8', 'replace')).group(1)
    opf = get(opf_path).decode('utf-8', 'replace'); base = posixpath.dirname(opf_path)
    href = {}
    for item in re.findall(r'<item\b[^>]*>', opf):
        i = re.search(r'\bid="([^"]+)"', item); h = re.search(r'\bhref="([^"]+)"', item)
        if i and h: href[i.group(1)] = unquote(h.group(1))
    out = []
    for idref in re.findall(r'<itemref\b[^>]*\bidref="([^"]+)"', opf):
        h = href.get(idref)
        if h and re.search(r'\.x?html?$', h, re.I): out.append(sentences_of(get(posixpath.normpath(posixpath.join(base, h))).decode('utf-8', 'replace')))
    return out
# ---------- the front matter
def own_types(html):
    """A file's own types: the epub:type words of its body and of every element that opens before its first text."""
    body = re.search(r'<body\b', html, re.I)
    if not body: return set()
    out = set(); at = body.start()
    for m in re.finditer(r'<([^>]*)>|([^<]+)', html[at:]):
        if m.group(2) is not None:
            if m.group(2).strip(): break
            continue
        tag = m.group(1)
        if tag.startswith(('/', '!', '?')): continue
        t = re.search(r'\bepub:type\s*=\s*["\']([^"\']*)', tag)
        if t: out |= set(t.group(1).lower().split())
    return out
def front_chars(path):
    """The characters (as read_sections counts them: each sentence's length and one) of the spine files before the
    book's body (phone_search.front_of): 0 for a text, or for a book whose first file is its body."""
    if path.endswith('.txt'): return 0.0
    if os.path.isdir(path):
        get = lambda n: open(os.path.join(path, n), 'rb').read()
    else:
        z = zipfile.ZipFile(path); get = lambda n: z.read(n)
    opf_path = re.search(r'full-path="([^"]+)"', get('META-INF/container.xml').decode('utf-8', 'replace')).group(1)
    opf = get(opf_path).decode('utf-8', 'replace'); base = posixpath.dirname(opf_path)
    href = {}; props = {}
    for item in re.findall(r'<item\b[^>]*>', opf):
        i = re.search(r'\bid="([^"]+)"', item); h = re.search(r'\bhref="([^"]+)"', item); pr = re.search(r'\bproperties="([^"]+)"', item)
        if i and h: href[i.group(1)] = unquote(h.group(1)); props[i.group(1)] = pr.group(1) if pr else ''
    marks = {}
    for ref in re.findall(r'<reference\b[^>]*>', opf):
        t = re.search(r'\btype="([^"]+)"', ref); h = re.search(r'\bhref="([^"#]+)', ref)
        if t and h: marks.setdefault(posixpath.normpath(posixpath.join(base, unquote(h.group(1)))), set()).add(t.group(1).lower())
    nav = [i for i, pr in props.items() if 'nav' in pr.split()]
    if nav:
        npath = posixpath.normpath(posixpath.join(base, href[nav[0]])); nh = get(npath).decode('utf-8', 'replace')
        m = re.search(r'<nav\b[^>]*epub:type="landmarks".*?</nav>', nh, re.S)
        if m:
            for a in re.findall(r'<a\b[^>]*>', m.group(0)):
                t = re.search(r'epub:type="([^"]+)"', a); h = re.search(r'\bhref="([^"#]+)', a)
                if t and h: marks.setdefault(posixpath.normpath(posixpath.join(posixpath.dirname(npath), unquote(h.group(1)))), set()).add(t.group(1).lower())
    rows = []
    for idref in re.findall(r'<itemref\b[^>]*\bidref="([^"]+)"', opf):
        h = href.get(idref)
        if not (h and re.search(r'\.x?html?$', h, re.I)): continue
        full = posixpath.normpath(posixpath.join(base, h)); html = get(full).decode('utf-8', 'replace')
        n = sum(len(x) + 1 for x in sentences_of(html))
        if n: rows.append((n, own_types(html), marks.get(full, set())))
    return front_of(rows)
# ---------- the two sounds
def reading(sents, lang, out):
    """The whole book read by the synthetic voice, kept: its features and the frame where each sentence begins."""
    keep = os.path.join(out, 'reading.npz')
    if os.path.exists(keep):
        d = np.load(keep); 
        if len(d['S']) == len(sents): return d['F'].astype(np.float32), d['S']
    F = []; S = []; n = 0; t0 = time.time()
    for k, s in enumerate(sents):
        f = mfcc(resample(speak(s, lang.encode()), RATE)); S.append(n); F.append(f); n += len(f)
        if k % 2000 == 1999: print('  the voice has read %d of %d sentences (%.0f s)' % (k + 1, len(sents), time.time() - t0), flush=True)
    F = np.concatenate(F); S = np.array(S); np.savez(keep, F=F.astype(np.float16), S=S)
    print('the synthetic voice read the book: %d sentences, %.1f hours of speech, in %.0f s' % (len(sents), n / FPS / 3600, time.time() - t0), flush=True)
    return F, S
def decode(files, out):
    pcms = []
    os.makedirs(os.path.join(out, 'pcm'), exist_ok=True)
    for k, f in enumerate(files):
        p = os.path.join(out, 'pcm', '%03d.pcm' % k)
        if not os.path.exists(p): subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', f, '-ac', '1', '-ar', '16000', '-f', 's16le', p], check=True)
        pcms.append(np.memmap(p, dtype=np.int16, mode='r'))
    return pcms
# ---------- finding one moment
def over_blocks(q, F, a, b):
    """The window laid over the reading between frames a and b, in blocks of 20 minutes: (fit, for each window frame its reading frame)."""
    best = (9.0, None); a = max(0, a); b = min(len(F), b)
    start = a
    while start < b:
        end = min(b, start + BLOCK)
        if end - start > len(q) // 2:
            path, fit = lay(q, F[start:end])
            if fit < best[0]: best = (fit, start + path)
        if end >= b: break
        start = end - OVER
    return best
def find(q, F, guess, bar, tries):
    """(fit, path, which try). The ladder: 6 minutes each side of the guess, 30 minutes each side, the whole book."""
    for n, half in enumerate((6 * 60 * FPS, 30 * 60 * FPS, None)):
        fit, path = over_blocks(q, F, 0, len(F)) if half is None else over_blocks(q, F, int(guess - half), int(guess + half))
        tries[n] += 1
        if path is not None and fit < bar: return fit, path, n
    return fit, path, 3
def main():
    ap = argparse.ArgumentParser(); ap.add_argument('--book', required=True); ap.add_argument('--audio', nargs='+', required=True); ap.add_argument('--lang', default='en-us')
    ap.add_argument('--out', required=True); ap.add_argument('--moments', type=int, default=40); ap.add_argument('--bar', type=float, default=2.80); ap.add_argument('--clips', type=int, default=10)
    ap.add_argument('--at', type=float, nargs='*', help='moments of your own, in seconds from the start of the first file'); ap.add_argument('--window', type=float, default=30.0)
    a = ap.parse_args(); os.makedirs(a.out, exist_ok=True); L = a.window
    sents = read_book(a.book); print('the book: %d sentences, %d letters' % (len(sents), sum(len(s) for s in sents)), flush=True)
    F, S = reading(sents, a.lang, a.out); pcms = decode(a.audio, a.out)
    durs = [len(p) / 16000 for p in pcms]; offs = np.concatenate([[0], np.cumsum(durs)]); total = offs[-1]
    print('the audiobook: %d file(s), %.2f hours; the synthetic reading is %.2f hours' % (len(pcms), total / 3600, len(F) / FPS / 3600), flush=True)
    moments = a.at if a.at else list(np.linspace(L, total - L, a.moments))
    rows = []; anchors = {}; tries = [0, 0, 0]; t0 = time.time()
    for g in moments:
        k = int(np.searchsorted(offs, g, side='right')) - 1; k = min(max(k, 0), len(pcms) - 1); t = g - offs[k]
        if t < L / 2 + 1 or t > durs[k] - L / 2 - 1: continue
        q = mfcc(np.asarray(pcms[k][int((t - L / 2) * 16000):int((t + L / 2) * 16000)]))
        if anchors.get(k):                                               # the nearest place already found in this file
            ta, fa, _ = min(anchors[k], key=lambda x: abs(x[0] - t)); known = [x[2] for x in anchors[k] if x[2] is not None]
            guess = fa + (t - ta) * (np.median(known) if known else PACE) * FPS
        else: guess = g / total * len(F)
        fit, path, n = find(q, F, guess, a.bar, tries)
        row = {'file': k, 't': round(t, 2), 'fit': round(float(fit), 3), 'believed': bool(fit < a.bar), 'try': n}
        if fit < a.bar:
            mid = int(path[len(path) // 2]); s = int(np.searchsorted(S, mid, side='right')) - 1
            first = int(np.argmax(path >= S[s])) if path[0] < S[s] else -1          # the window frame where the sentence begins
            row.update(sentence=s, frame=mid, text=sents[s][:160], sentence_starts=None if first < 0 else round(t - L / 2 + first / FPS, 2))
            far = (mid + len(F) // 2) % len(F); cfit, _ = over_blocks(q, F, far - 6 * 60 * FPS, far + 6 * 60 * FPS); row['control_fit'] = round(float(cfit), 3)
            prev = [x for x in anchors.get(k, []) if x[0] < t]
            pace = (mid - prev[-1][1]) / FPS / (t - prev[-1][0]) if prev else None
            anchors.setdefault(k, []).append((t, mid, pace)); anchors[k].sort()
        rows.append(row)
    took = time.time() - t0
    # ---------- the checks
    ok = [r for r in rows if r['believed']]; out_of_line = 0
    for k in set(r['file'] for r in ok):
        seq = sorted([r for r in ok if r['file'] == k], key=lambda r: r['t'])
        for x, y in zip(seq, seq[1:]):
            pace = (y['frame'] - x['frame']) / FPS / max(1e-6, y['t'] - x['t'])     # seconds of reading to a second of sound
            y['pace'] = round(pace, 2)
            if not (0.35 <= pace <= 2.6): y['out_of_line'] = True; out_of_line += 1
    controls = [r for r in ok if r.get('control_fit', 9) < a.bar]
    fits = np.array([r['fit'] for r in ok]) if ok else np.array([9.0]); cf = np.array([r['control_fit'] for r in ok]) if ok else np.array([9.0]); refused = np.array([r['fit'] for r in rows if not r['believed']] or [9.0])
    rep = ['Book: %s' % a.book, 'Audio: %d file(s), %.2f h. Voice: espeak-ng "%s". Window %.0f s. Bar %.2f.' % (len(pcms), total / 3600, a.lang, L, a.bar), '',
           'Moments tried: %d. Believed: %d. Refused: %d.' % (len(rows), len(ok), len(rows) - len(ok)),
           'Found by the near search: %d; by the wider search: %d; by the whole-book search: %d.' % tuple(sum(1 for r in ok if r['try'] == n) for n in (0, 1, 2)),
           'ORDER check: believed moments out of line with their neighbors: %d (should be 0).' % out_of_line,
           'CONTROL check: the same sound believed in a far-off part of the book: %d of %d (should be 0).' % (len(controls), len(ok)),
           'Fit of the believed: least %.2f, middle %.2f, most %.2f. Fit of the controls: least %.2f, middle %.2f. Fit of the refused: least %.2f.' % (fits.min(), np.median(fits), fits.max(), cf.min(), np.median(cf), refused.min()),
           'Time: %.1f s a moment (the reading of the book not counted).' % (took / max(1, len(rows))), '', 'CLIPS for the ear (each should begin at the first word of its sentence):']
    os.makedirs(os.path.join(a.out, 'clips'), exist_ok=True); with_start = [r for r in ok if r.get('sentence_starts') is not None]
    for i, r in enumerate(with_start[::max(1, len(with_start) // max(1, a.clips))][:a.clips]):
        s0 = int(max(0, r['sentence_starts']) * 16000); name = 'clip_%02d.wav' % (i + 1)
        w = wave.open(os.path.join(a.out, 'clips', name), 'wb'); w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000); w.writeframes(np.asarray(pcms[r['file']][s0:s0 + 8 * 16000]).tobytes()); w.close()
        rep.append('  %s  (file %d at %d:%02d:%04.1f)  "%s"' % (name, r['file'] + 1, r['sentence_starts'] // 3600, r['sentence_starts'] % 3600 // 60, r['sentence_starts'] % 60, r['text'][:110]))
    open(os.path.join(a.out, 'report.txt'), 'w', encoding='utf-8').write('\n'.join(rep) + '\n')
    with open(os.path.join(a.out, 'moments.jsonl'), 'w', encoding='utf-8') as f:
        for r in rows: f.write(json.dumps(r, ensure_ascii=False) + '\n')
    print('\n'.join(rep))
if __name__ == '__main__': main()
