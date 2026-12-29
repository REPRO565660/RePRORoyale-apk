"""Показывает, чем занята память: разбирает снимок памяти Android (hprof)."""
import struct, sys, collections
d = open(sys.argv[1], 'rb').read(); p = d.index(b'\0') + 1
S = struct.unpack_from('>I', d, p)[0]; p += 12
F = '>I' if S == 4 else '>Q'
ident = lambda o: struct.unpack_from(F, d, o)[0]
u4 = lambda o: struct.unpack_from('>I', d, o)[0]
size = {2: S, 4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}
names, cls = {}, {}
count, total = collections.Counter(), collections.Counter()
big, inst = {}, []
roots = {0xff: S, 1: 2*S, 2: S+8, 3: S+8, 4: S+4, 5: S, 6: S+4, 7: S, 8: S+8, 0x89: S, 0x8a: S, 0x8b: S, 0x8c: S, 0x8d: S, 0x8e: S+8, 0xfe: 4+S}
while p < len(d):
    tag = d[p]; n = u4(p + 5); q = p + 9; e = q + n; p = e
    if tag == 1: names[ident(q)] = d[q+S:e].decode('utf8', 'replace')
    elif tag == 2: cls[ident(q+4)] = ident(q+8+S)
    elif tag in (0xc, 0x1c):
        while q < e:
            t = d[q]; q += 1
            if t in roots: q += roots[t]
            elif t == 0x20:
                q += 7*S + 8
                k = struct.unpack_from('>H', d, q)[0]; q += 2
                for _ in range(k): q += 3 + size[d[q+2]]
                k = struct.unpack_from('>H', d, q)[0]; q += 2
                for _ in range(k): q += S + 1 + size[d[q+S]]
                k = struct.unpack_from('>H', d, q)[0]; q += 2 + k*(S+1)
            elif t == 0x21:
                c = ident(q+S+4); n2 = u4(q+2*S+4); q += 2*S + 8
                count[c] += 1; total[c] += n2 + 8; inst.append((c, q, n2)); q += n2
            elif t == 0x22:
                o = ident(q); n2 = u4(q+S+4); c = ident(q+S+8); q += 2*S + 8
                count[c] += 1; total[c] += n2*S + 12; inst.append((c, q, n2*S)); q += n2*S
                if n2*S > 16000: big[o] = n2*S
            elif t in (0x23, 0xc3):
                o = ident(q); n2 = u4(q+S+4); ty = d[q+S+8]; q += S + 9
                b = n2*size[ty]; k = 'prim%d' % ty
                count[k] += 1; total[k] += b + 12
                if b > 16000: big[o] = b
                if t == 0x23: q += b
            else: raise SystemExit('tag %x' % t)
name = lambda c: c if isinstance(c, str) else names.get(cls.get(c), '?')
for c, b in total.most_common(22): print('%8.1f MB %8d  %s' % (b/1e6, count[c], name(c)))
sizes = collections.Counter(big.values())
print('BIG', [(s, n, round(s*n/1e6, 1)) for s, n in sorted(sizes.items(), key=lambda x: -x[0]*x[1])[:8]])
ref = collections.Counter()
for c, o, n in inst:
    for i in range(0, n - S + 1, 1 if n < 400 else S):
        v = ident(o + i)
        if v in big: ref[(name(c), big[v])] += 1
for (c, s), n in ref.most_common(12): print('REF', n, s, c)
