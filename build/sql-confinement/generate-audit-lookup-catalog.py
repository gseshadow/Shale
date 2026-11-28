#!/usr/bin/env python3
"""Generate a read-only runtime extension; never rewrite frozen V2 installers or receipts."""
from pathlib import Path
import argparse
ROOT=Path(__file__).resolve().parents[2]
BASE=ROOT/'shale-data/src/main/resources/ai/confinement-v2-catalog.sql'
TARGET=ROOT/'shale-data/src/main/resources/ai/confinement-v2-audit-lookup-catalog.sql'
GUARD=ROOT/'build/sql-confinement/audit-lookup-index-v1-guard.sql'
ANCHOR='WHERE OBJECT_NAME(i.object_id) IN(SELECT Name FROM @caseObjects) ORDER BY'
FILTER='WHERE OBJECT_NAME(i.object_id) IN(SELECT Name FROM @caseObjects) AND (@ShaleAuditLookupIndex IS NULL OR i.object_id<>@ShaleAuditLookupObject OR i.index_id<>@ShaleAuditLookupIndex) ORDER BY'
def generate():
 base=BASE.read_text();assert base.count(ANCHOR)==1
 return GUARD.read_text()+'\n'+base.replace(ANCHOR,FILTER,1)
if __name__=='__main__':
 parser=argparse.ArgumentParser();parser.add_argument('--check',action='store_true');args=parser.parse_args();result=generate()
 if args.check:
  if not TARGET.is_file() or TARGET.read_text()!=result:raise SystemExit('AUDIT_LOOKUP_RUNTIME_RESOURCE_STALE')
 else:TARGET.write_text(result)
 print('AUDIT_LOOKUP_RUNTIME_RESOURCE_PASS')
