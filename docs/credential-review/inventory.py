"""Run from repository root with the Trace.java output on stdin."""
import csv, re, sys
from collections import defaultdict, deque
from pathlib import Path

out = Path(__file__).parent
edges, back, source = defaultdict(set), defaultdict(set), {}
# Keep direct calls visible even if a forbidden target reappears.
# Only virtual dispatch to implementations absent from the client is excluded.
client_edges = defaultdict(set)
for line in sys.stdin:
    kind, a, b = line.rstrip('\n\r').split('\t')
    if kind == 'M':
        source[a] = b
    else:
        if kind != 'I' or not b.startswith(('com.shale.data.', 'com.shale.server.')):
            client_edges[a].add(b)
        edges[a].add(b)
        back[b].add(a)


def walk(roots, graph):
    q = deque(sorted(roots))
    parent = dict.fromkeys(q)
    while q:
        n = q.popleft()
        for child in sorted(graph.get(n, ())):
            if child not in parent:
                parent[child] = n
                q.append(child)
    return parent


def short(m):
    return m.split('(')[0].split('.')[-1]


def path(n, parents):
    result = []
    while n:
        result.append(short(n))
        n = parents[n]
    return ' > '.join(reversed(result))


def write(name, header, rows):
    with (out / (name+'.csv')).open('w', newline='', encoding='utf8') as f:
        w = csv.writer(f, lineterminator='\n')
        w.writerow(header.split())
        w.writerows(sorted(rows))


def ui(n):
    return n.startswith(('com.shale.ui.', 'com.shale.desktop.', 'com.shale.updater.'))


fx = {}
for p in sorted(Path('.').glob('shale-*/src/main/**/*.fxml')):
    s = p.read_text(encoding='utf8')
    for c in re.findall(r'fx:controller="([\w.]+)"', s):
        fx[c] = {'initialize', *re.findall(r'="#(\w+)"', s)}
roots = {n for n in source if short(n) in ('MainApp#start', 'ShaleLauncher#main')
         or n.partition('#')[2].split('(')[0] in fx.get(n.partition('#')[0], ())}
desktop = walk(roots, client_edges)
api = {}
for n, loc in source.items():
    if loc.startswith('shale-server/') and 'Controller.java:' in loc:
        # A synthetic enum constructor can share a source line with the next mapping.
        owner, _, method = n.partition('#')
        if method.partition('(')[0] == owner.rsplit('.', 1)[-1].rsplit('$', 1)[-1]:
            continue
        file, num = loc.rsplit(':', 1)
        lines = Path(file).read_text(encoding='utf8').splitlines()
        snippet = ' '.join(lines[int(num)-1:int(num)+12]).split(re.sub(r'^<.*?>', '', short(n).split('#')[1])+'(')[0]
        match = re.search(r'@(Get|Post|Put|Delete|Patch)Mapping(?:\s*\(\s*(?:value\s*=\s*)?"([^"]*)")?', snippet)
        if match and not re.search(r'(?:^|\s)public\s+[\w.<>?, ]+\s+\w+\(',snippet[:match.start()]):
            prefix = re.search(r'@RequestMapping\(\s*(?:value\s*=\s*)?"([^"]*)"', '\n'.join(lines))
            api[n] = match[1].upper()+' '+(prefix[1] if prefix else '')+(match[2] or '')
server = walk(api, edges)
sql = {n for n in back if n.startswith(('java.sql.', 'javax.sql.', 'com.zaxxer.')) and
       re.search(r'#(execute\w*|prepare\w*|getConnection|commit|rollback|addBatch)\(', n)}
db = walk(sql, back)
client_back = defaultdict(set)
for caller, targets in client_edges.items():
    for target in targets:
        client_back[target].add(caller)
client_db = walk(sql, client_back)
write('api', 'route handler location', [(v,k,source[k]) for k,v in api.items()])
write('calls', 'caller location target', [(c, source[c], n) for n in db if not ui(n) and short(n).split('#')[0]!=short(n).split('#')[1]
                                        for c in back[n] if ui(c) and c in desktop and c in source])
write('types','name file',[(p.stem,p.as_posix()) for p in Path('.').glob('shale-*/src/main/java/**/*.java')
      if re.search('Dto|Request|Response|Service|Adapter|Port|Gateway|Verifier',p.stem)])
write('server', 'class file', {(n.split('#')[0],v.rsplit(':',1)[0]) for n,v in source.items()
                                if v.startswith('shale-server/') and n.startswith('com.shale.')})
rows = []
for n in sorted(source):
    if n not in db:
        continue
    if not any(t in sql for t in edges[n]) and not any(ui(c) and not ui(n) for c in back[n]):
        continue
    status = ('desktop' if n in desktop and n in client_db else
              'shared contract' if n in desktop else 'API' if n in server else 'unresolved')
    feature, method = short(n).split('#',1)
    read = re.match('currentActor|partyCatalog|participants|notificationHigh|get|find|read|list|load|count|is|has|search|fetch|lookup|resolve|select|check|exists|require|verify',method)
    write_op = re.match('append|sync|populate|merge|confirm|reset|mutate|deactivate|reorder|configure|reactivate|acknowledge|rename|save|create|insert|update|delete|set|add|remove|mark|assign|record|log|revoke|end|upsert|replace|apply|restore|change|archive|clear|complete|soft|link|unlink|move|enroll|heartbeat',method)
    rw = 'R' if read else 'W' if write_op else 'review'
    direct = ','.join(sorted({short(t) for t in edges[n] if t in sql}))
    auth = 'authentication' if 'Auth' in feature else 'privilege review' if re.search('Admin|Settings|Role|Audit|Release|User',feature) else 'tenant + resource'
    boundary = any(c in desktop and ui(c) and not ui(n) for c in back[n])
    if method == 'login':
        rw = 'R + session'
    if method == 'getConnection':
        rw = 'context'
    if method == feature:
        continue
    origin = n
    while server.get(origin):
        origin = server[origin]
    rows.append([status,'entry' if boundary else 'internal',feature,source[n],n,direct or 'adapter',rw,auth,
                 'read + audit' if read else 'atomic + audit review',
                 'M' if read and n in server else 'L',
                 path(n,desktop) if n in desktop else '',
                 api.get(origin, ''), path(n,server) if n in server else 'no traced route',
                 'server implementation outside client classpath' if status == 'shared contract' else 'verify DTO and policy' if n in server else 'map or add endpoint'])
write('inventory','scope layer feature source method mechanism intent authorization transaction size desktop_path route API_path gap',rows)
assert len(api) == len(set(api.values())) == 308, "Reconcile mapping changes"
assert not (desktop.keys() & client_db.keys()), "Client execution reaches SQL"
assert not any(n.startswith('com.shale.data.') for n in desktop)
assert not any('MaterialItemDao#' in n for n in desktop)
print(len(roots),len(api),len(rows))
