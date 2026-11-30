import http.server,http.client,ssl,threading,socketserver,socket,select,json,time
from pathlib import Path
from urllib.parse import urlsplit
root=Path(__file__).resolve().parents[2];p=root/'work/pr-c2-harness'
lock=threading.Lock()
def report_stage(path, body):
 stages={'/mcp':'MCP','/.well-known/oauth-protected-resource/mcp':'RESOURCE_METADATA',
         '/.well-known/oauth-authorization-server/oauth/mcp':'AS_METADATA','/oauth/mcp/register':'REGISTER',
         '/oauth/mcp/authorize':'AUTHORIZE','/oauth/mcp/consent':'CONSENT',
         '/oauth/mcp/token':'TOKEN','/oauth/mcp/revoke':'REVOKE','/oauth/mcp/onboarding':'ONBOARDING',
         '/oauth/mcp/approval':'APPROVAL','/api/auth/login':'LOGIN','/api/mcp/connections':'CONNECTIONS'}
 stage=stages.get(path,'OTHER')
 if stage=='MCP':
  try:
   method=json.loads(body).get('method')
   return {'server/discover':'DISCOVER','initialize':'LEGACY_PROBE',
           'tools/list':'LIST','tools/call':'CALL'}.get(method,'MCP')
  except (ValueError,AttributeError,TypeError):pass
 return stage

class Front(http.server.BaseHTTPRequestHandler):
 def log_message(self,*a):pass
 def do_GET(self):self.serve()
 def do_POST(self):self.serve()
 def do_OPTIONS(self):self.serve()
 def serve(self):
  u=urlsplit(self.path);accept=self.headers.get('Accept','')
  static=self.command=='GET' and not u.path.startswith(('/api/','/.well-known/','/mcp')) and not (u.path.startswith('/oauth/') and (u.query or accept=='application/json'))
  if static:
   name=u.path.lstrip('/') if u.path.startswith('/assets/') else 'index.html'
   f=root/'shale-web/dist'/name
   if not f.exists():self.send_error(404);return
   b=f.read_bytes();self.send_response(200);self.send_header('Content-Type','text/javascript' if name.endswith('.js') else 'text/css' if name.endswith('.css') else 'text/html');self.send_header('Content-Length',str(len(b)));self.send_header('Cache-Control','no-store');self.end_headers();self.wfile.write(b);return
  b=self.rfile.read(int(self.headers.get('Content-Length','0')))
  h={k:v for k,v in self.headers.items() if k.lower() not in ('host','connection','accept-encoding','content-length')};h['Host']='shale.test'
  stage=report_stage(u.path,b)
  start=time.monotonic();c=http.client.HTTPConnection('127.0.0.1',18080,timeout=15)
  try:
   c.request(self.command,self.path,b,h);r=c.getresponse();data=r.read()
   self.send_response(r.status)
   for k,v in r.getheaders():
    if k.lower() not in ('transfer-encoding','connection','content-length'):self.send_header(k,v)
   self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)
   with lock,open(p/'http-evidence.jsonl','a') as f:
    f.write(json.dumps({'stage':stage,'status':r.status,'elapsedMs':round((time.monotonic()-start)*1000)})+'\n')
  except Exception:self.send_error(502)
  finally:c.close()
class Proxy(socketserver.StreamRequestHandler):
 def handle(self):
  first=self.rfile.readline().decode().strip();h=[]
  while self.rfile.readline() not in (b'\r\n',b'\n',b''):pass
  if first!='CONNECT shale.test:443 HTTP/1.1':self.wfile.write(b'HTTP/1.1 403 Forbidden\r\n\r\n');return
  with socket.create_connection(('127.0.0.1',443)) as s:
   self.wfile.write(b'HTTP/1.1 200 Connection established\r\n\r\n');self.wfile.flush()
   while True:
    readable,_,_=select.select([s,self.connection],[],[],30)
    if not readable:return
    for source in readable:
     b=source.recv(65536)
     if not b:return
     (self.connection if source is s else s).sendall(b)
if __name__=='__main__':
 proxy=socketserver.ThreadingTCPServer(('127.0.0.1',18081),Proxy);proxy.daemon_threads=True
 threading.Thread(target=proxy.serve_forever,daemon=True).start()
 s=http.server.ThreadingHTTPServer(('127.0.0.1',443),Front)
 c=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);c.load_cert_chain(p/'web.crt',p/'web.key');s.socket=c.wrap_socket(s.socket,server_side=True)
 print('Disposable TLS frontend and scoped CONNECT proxy ready',flush=True);s.serve_forever()
