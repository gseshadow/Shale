"""Derive private remembered authority without rewriting the frozen browser authority."""
import argparse
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
BUILD=ROOT/'build/sql-confinement'

def expected():
    original=(BUILD/'external-v2-modules.sql').read_text()
    start=original.index('CREATE PROCEDURE dbo.AiExternalOAuthAuthorityV2')
    original=original[start:original.index('\nGO\n',start)]
    assert original.count("w.ClientType='WEB'")==1
    successor=original.replace('dbo.AiExternalOAuthAuthorityV2','dbo.AiRememberedOAuthAuthorityV1',1)
    successor=successor.replace('@Web','@Anchor').replace("w.ClientType='WEB'","w.ClientType='DESKTOP' AND w.ApplicationInstanceId IS NULL")
    wrapper=(BUILD/'remembered-v1-authority-wrapper.sql').read_text()
    return ('/* Generated private successor: original metadata, account, tenant, scope, key and control checks retained.\n'
            '   Only the independently issued native anchor replaces original WEB liveness. No grants. */\n'
            +successor+'\nGO\n'+wrapper)

if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--check',action='store_true');args=p.parse_args()
    target=BUILD/'remembered-v1-authority.sql'
    if args.check:
        if not target.exists() or target.read_text()!=expected():raise SystemExit('Stale remembered authority source')
    else:target.write_text(expected())
