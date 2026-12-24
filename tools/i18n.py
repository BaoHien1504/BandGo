#!/usr/bin/env python3
"""Tìm chữ tiếng Việt trong mã Kotlin chưa có trong bảng dịch app/src/main/assets/en.tsv.
Dùng: tools/i18n.py          in các câu chưa có trong bảng
      tools/i18n.py --all    in hết các câu, kèm tên file
Chỗ chèn biến ${...} ghi là {}. Vài câu báo thiếu là mẩu ghép (dịch ở câu đã ghép) hoặc chữ chỉ dùng để so khớp: xem rồi bỏ qua."""
import re, glob, os, sys
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'app/src/main/java/com/jun/bandnav')
VI = re.compile('[À-ỹđĐ]')

def literals(s):
    """(vị trí, câu) của mọi chuỗi, kể cả chuỗi nằm trong ${...}."""
    out = []; i = 0; n = len(s)
    def code(i, stop):
        depth = 0
        while i < n:
            c = s[i]
            if s.startswith('//', i): i = s.find('\n', i); i = n if i < 0 else i; continue
            if s.startswith('/*', i): j = s.find('*/', i); i = n if j < 0 else j + 2; continue
            if s.startswith('"""', i): i = re.compile(r'""".*?"""+', re.S).match(s, i).end(); continue
            if c == "'":
                m = re.compile(r"'(\\u....|\\.|[^\\])'").match(s, i); i = m.end() if m else i + 1; continue
            if c == '"': i = string(i); continue
            if c == '{': depth += 1
            if c == '}':
                if stop and depth == 0: return i + 1
                depth -= 1
            i += 1
        return i
    def string(i):
        start = i; i += 1; t = ''
        while s[i] != '"':
            if s[i] == '\\': t += {'n': '\n', '"': '"', '\\': '\\', '$': '$', 't': '\t'}.get(s[i+1], '\\' + s[i+1]); i += 2; continue
            if s.startswith('${', i): t += '{}'; i = code(i + 2, True); continue
            m = re.compile(r'\$[A-Za-z_]\w*').match(s, i)
            if m: t += '{}'; i = m.end(); continue
            t += s[i]; i += 1
        out.append((start, t)); return i + 1
    code(0, False)
    return out

def all_strings():
    r = []
    for f in sorted(glob.glob(SRC + '/**/*.kt', recursive=True)):
        s = open(f, encoding='utf-8').read()
        for pos, t in sorted(literals(s)):
            if VI.search(t): r.append((os.path.basename(f), s.count('\n', 0, pos) + 1, t, s))
    return r

if __name__ == '__main__':
    norm = lambda t: re.sub(r'\{[#mM]?\}', '{}', t).strip().lower()
    have = {norm(l.split('\t')[0]) for l in open(os.path.join(ROOT, 'app/src/main/assets/en.tsv'), encoding='utf-8')}
    for f, l, t, _ in all_strings():
        if f in ('Province.kt', 'GuidanceParser.kt', 'Translator.kt', 'I18n.kt'): continue
        parts = [p for q in t.split('\n') for p in q.split(' · ') if VI.search(p)]
        if '--all' in sys.argv or not (norm(t) in have or all(norm(p) in have for p in parts)): print(f'{f}:{l}\t{t!r}')
