"""Drive the stock client's local browser authorization and retain closed stage timings."""
import argparse
import asyncio
import json
import os
from pathlib import Path
import re
import shutil
import time
from urllib.parse import parse_qs, urlsplit

ROOT = Path(__file__).resolve().parents[2]
RUN = ROOT / 'work/pr-c2-harness'
ACCOUNTS = {
    'a': 'admin@example.invalid',
    'b': 'badmin@example.invalid',
    'employee-one': 'a72@example.invalid',
    'employee-two': 'a73@example.invalid',
    'other-employee': 'b82@example.invalid',
}


def browser_targets(value):
    request = urlsplit(value)
    if (request.scheme, request.netloc, request.path, request.fragment) != (
            'https', 'shale.test', '/oauth/mcp/authorize', ''):
        raise ValueError('FIXTURE_AUTHORIZATION_TARGET_REFUSED')
    callbacks = parse_qs(request.query).get('redirect_uri', [])
    if len(callbacks) != 1 or not re.fullmatch(
            r'http://(?:127\.0\.0\.1|localhost):[1-9]\d{3,4}/(?:oauth/)?callback', callbacks[0]):
        raise ValueError('FIXTURE_CALLBACK_TARGET_REFUSED')
    try:
        port = urlsplit(callbacks[0]).port
    except ValueError:
        raise ValueError('FIXTURE_CALLBACK_TARGET_REFUSED') from None
    if port < 1024:
        raise ValueError('FIXTURE_CALLBACK_TARGET_REFUSED')
    return callbacks[0]


async def sign_in(page, actor):
    await page.get_by_role('heading', name='Sign in', exact=True).wait_for(timeout=20_000)
    await page.get_by_label('Email', exact=True).fill(ACCOUNTS[actor])
    password = (ROOT / 'work/pr-c2-sql-runtime/browser-password').read_text()
    await page.get_by_label('Password', exact=True).fill(password)
    await page.get_by_role('button', name='Sign in', exact=True).click()


async def run(actor, expected, decision, signed_in, stages):
    from playwright.async_api import async_playwright

    started = time.monotonic()

    def passed(stage):
        stages.append({'stage': stage, 'status': 'PASS', 'elapsedMs': round((time.monotonic() - started) * 1000)})

    async with async_playwright() as playwright:
        profile = RUN / f'firefox-profile-{actor}'
        if not profile.exists():
            profile.mkdir(mode=0o700)
            for name in ('cert9.db', 'key4.db', 'pkcs11.txt'):
                shutil.copy2(RUN / 'firefox-profile' / name, profile / name)

        context = await playwright.firefox.launch_persistent_context(str(profile), headless=True,
            firefox_user_prefs={'network.dns.localDomains': 'shale.test', 'network.proxy.type': 0})
        try:
            await context.clear_cookies()
            await context.clear_permissions()
            page = await context.new_page()
            private_url = RUN / f'browser-url-{actor}'
            for _ in range(600):
                if private_url.is_file():
                    break
                await asyncio.sleep(.5)
            url = private_url.read_text()
            callback = browser_targets(url)
            await page.route('**/*', lambda route: route.continue_()
                if route.request.url.startswith(('https://shale.test/', callback + '?')) else route.abort())

            if signed_in:
                await page.goto('https://shale.test/login')
                await sign_in(page, actor)
                await page.get_by_role('heading', name='Sign in', exact=True).wait_for(
                    state='hidden', timeout=20_000)
                passed('EXISTING_WEB_SESSION')
            await page.goto(url)
            passed('AUTHORIZE_NAVIGATION')
            if not signed_in:
                await sign_in(page, actor)

            approval = page.get_by_role('button', name='Approve tenant application', exact=True)
            consent = page.get_by_role('button', name='Approve access', exact=True)
            if expected == 'approve-application':
                await approval.wait_for(timeout=25_000)
                passed('TENANT_REVIEW_REQUIRED')
                await approval.click()
            elif expected == 'pending':
                await page.get_by_role('button', name='Check approval', exact=True).wait_for(timeout=25_000)
                if await approval.count() or await consent.count():
                    raise AssertionError('ORDINARY_EMPLOYEE_PENDING_BOUNDARY')
                passed('EMPLOYEE_PENDING')
                return

            await consent.wait_for(timeout=25_000)
            if await approval.count():
                raise AssertionError('PERSONAL_CONSENT_MUST_BE_SEPARATE')
            passed('PERSONAL_CONSENT')
            if decision == 'deny':
                await page.get_by_role('button', name='Deny', exact=True).click()
            else:
                await consent.click()
            passed('PERSONAL_DECISION')
            await page.wait_for_url(re.compile('^' + re.escape(callback) + r'\?'), timeout=20_000)
            keys = parse_qs(urlsplit(page.url).query)
            if decision == 'deny':
                if keys.get('error') != ['access_denied'] or 'code' in keys:
                    raise AssertionError('DENIAL_CALLBACK_REQUIRED')
            elif not all(len(keys.get(key, [])) == 1 for key in ('code', 'state', 'iss')):
                raise AssertionError('BOUND_CALLBACK_REQUIRED')
            passed('CALLBACK_DENIED' if decision == 'deny' else 'CALLBACK_APPROVED')
        finally:
            await context.close()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('actor', nargs='?', choices=ACCOUNTS, default='a')
    parser.add_argument('--expected', choices=('approve-application', 'approved', 'pending'),
                        default='approve-application')
    parser.add_argument('--decision', choices=('approve', 'deny'), default='approve')
    parser.add_argument('--signed-in', action='store_true')
    args = parser.parse_args()
    if args.expected == 'approve-application' and args.actor not in ('a', 'b'):
        parser.error('Tenant approval requires a seeded administrator actor.')
    os.environ.setdefault('XDG_CACHE_HOME', str(RUN / 'cache'))
    os.environ.setdefault('PLAYWRIGHT_BROWSERS_PATH', str(ROOT / 'work/pr-c2-browsers'))
    stages = []
    try:
        asyncio.run(run(args.actor, args.expected, args.decision, args.signed_in, stages))
    except Exception as failure:
        # Browser traces can contain password fields and callback query values.
        detail = str(failure)
        category = ('ASSERTION' if isinstance(failure, AssertionError)
                    else 'TIMEOUT' if 'Timeout' in type(failure).__name__
                    else 'CALLBACK_CONNECTION' if 'CONNECTION_REFUSED' in detail
                    else 'BROWSER_FLOW')
        stages.append({'stage': category, 'status': 'FAIL'})
    (RUN / f'browser-{args.actor}.json').write_text(json.dumps(stages, indent=2))
    print(json.dumps(stages))
    return int(stages[-1]['status'] != 'PASS')


if __name__ == '__main__':
    raise SystemExit(main())
