"""Headless test opener: open the stock CLI's own URL without logging state/code values."""
import re,sys,time
from pathlib import Path
from urllib.parse import urlsplit,parse_qs
source=Path(sys.argv[1]);label=sys.argv[2]
assert re.fullmatch('[a-z][a-z-]{0,30}',label), 'Closed fixture label required'
root=Path(__file__).resolve().parents[2]
for _ in range(120):
 if source.exists():
  m=re.search(r'https://shale\.test/oauth/mcp/authorize\?[^\s\x1b]+',source.read_text())
  if m:
   assert {'client_id','state','redirect_uri','code_challenge'}<=parse_qs(urlsplit(m[0]).query).keys()
   p=(root/'work/pr-c2-harness')/('browser-url-'+label);p.write_text(m[0]);p.chmod(0o600)
   print('Captured stock browser URL; values remain private');break
 time.sleep(.5)
else:raise SystemExit('Stock client did not produce an authorization URL')
