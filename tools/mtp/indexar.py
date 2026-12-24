"""Converte `busybox ls -leAR /mnt/internal_sd` em INSERTs para a tabela files do MediaProvider."""
import calendar, sys, time
lista, saida = sys.argv[1], sys.argv[2]
cur = None; ents = []
for l in open(lista, encoding='utf-8', errors='surrogateescape').read().split('\n'):
    if not l: continue
    if l.startswith('/') and l.endswith(':'): cur = l[:-1]; continue
    p = l.split(None, 10)
    if len(p) < 11 or p[0][0] not in '-d' or p[10].startswith('.'): continue
    try: t = calendar.timegm(time.strptime(' '.join(p[6:10]), '%b %d %H:%M:%S %Y'))
    except Exception: t = 0
    ents.append((cur + '/' + p[10], p[0][0] == 'd', int(p[4]), t))
ents = [e for e in ents if '/.' not in e[0]]
ents.sort(key=lambda e: (e[0].count('/'), e[0]))
def jh(s):  # String.hashCode() do Java (bucket_id)
    h = 0
    for ch in s:
        c = ord(ch)
        for u in ([c] if c < 0x10000 else [0xD800 + ((c - 0x10000) >> 10), 0xDC00 + ((c - 0x10000) & 0x3FF)]):
            h = (31 * h + u) & 0xFFFFFFFF
    return h - (1 << 32) if h >= 1 << 31 else h
q = lambda s: "'" + s.replace("'", "''") + "'"
now = int(time.time()); out = ['BEGIN;']
for path, isdir, size, t in ents:
    parent, name = path.rsplit('/', 1)
    title = name if isdir or '.' not in name else name.rsplit('.', 1)[0]
    pid = '0' if parent == '/mnt/internal_sd' else '(SELECT _id FROM files WHERE _data=%s)' % q(parent)
    out.append("INSERT OR IGNORE INTO files(_data,_size,format,parent,date_added,date_modified,title,bucket_id,"
               "bucket_display_name,media_type,storage_id,is_drm) VALUES(%s,%d,%d,%s,%d,%d,%s,'%d',%s,0,65537,0);"
               % (q(path), 0 if isdir else size, 12289 if isdir else 12288, pid, now, t, q(title),
                  jh(parent.lower()), q(parent.rsplit('/', 1)[1])))
out.append('COMMIT;')
open(saida, 'w', encoding='utf-8', errors='surrogateescape').write('\n'.join(out) + '\n')
print(len(ents), 'arquivos')
