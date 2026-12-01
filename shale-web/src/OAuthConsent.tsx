import { useEffect, useRef, useState } from 'react';
import { apiBaseUrl, type AuthenticatedUser } from './api';
import { captureSessionRequestGuard, sessionFetch } from './sessionRequests';
import { ActionButton, SecondaryButton, Feedback, PageHeader, LoadingState, ToolbarActions } from './ui/primitives';

const permissions: Record<string, string> = {
  'cases.search': 'Search cases and read minimized case summaries',
  'cases.overview.read': 'Read minimized case overviews',
};
type Consent = { client_id: string; client_name: string; scopes: string[]; state: string; tenant: number; user: number;
  expires_at: string; intent_expires_at: string; notice: string; remembered_connection?: boolean };
type Onboarding = { client_id: string; client_name: string; tenant: number; user: number; admin: boolean;
  state: 'PENDING' | 'APPROVED' | 'UNAPPROVED' | 'APPROVAL_REVIEW_REQUIRED' | 'PUBLICATION_REVIEW_REQUIRED';
  approval_id?: string; approval_version?: string; approval_state?: 'PENDING' | 'APPROVED'; approval_lifetime?: 'TIMED' | 'UNTIL_REVOKED' };
type ApprovalNeeded = Exclude<Onboarding['state'], 'APPROVED'>;
const approvalGuidance: Record<ApprovalNeeded, { title: string; next: string }> = {
  PENDING: {
    title: 'Waiting for tenant approval',
    next: 'Your Shale administrator must review this application and the permissions below.',
  },
  UNAPPROVED: {
    title: 'Tenant approval required',
    next: 'Ask your Shale administrator to review this application and the permissions below.',
  },
  APPROVAL_REVIEW_REQUIRED: {
    title: 'Renewed tenant approval required',
    next: 'The application or its approval changed. An administrator must review and replace the previous approval.',
  },
  PUBLICATION_REVIEW_REQUIRED: {
    title: 'Application review required',
    next: 'Ask your Shale administrator to verify the current application details before trying to connect again.',
  },
};
type OAuthStage = 'REQUEST' | 'ONBOARDING' | 'APPROVAL' | 'AUTHORIZE' | 'CONSENT' | 'DECISION';
class OAuthRequestFailure extends Error {
  constructor(readonly reference: string) { super('Authorization request failed.'); }
}
export const OAUTH_REQUEST_TIMEOUT_MS = 60_000;
export function oauthRequestDeadline(): number {
  return apiBaseUrl() === 'https://shale-mcp-acceptance.azurewebsites.net' &&
    import.meta.env.VITE_SHALE_MCP_ACCEPTANCE_BROWSER === 'true' ? 600000 : OAUTH_REQUEST_TIMEOUT_MS;
}
function failureMessage(error: unknown, stage: OAuthStage): { reference: string; detail: string } {
  const reference = error instanceof OAuthRequestFailure ? error.reference : `${stage}_INVALID_RESPONSE`;
  const reason = reference.endsWith('_TIMEOUT') ? 'The request timed out. ' : '';
  const recovery = stage === 'APPROVAL'
    ? 'Tenant approval may already have been saved. Start a fresh request to check its status before trying to approve again.'
    : stage === 'DECISION'
      ? 'Check the assistant first. If you approved access, use Shale Settings → Connected apps to check whether a personal connection was saved. Before retrying an incomplete connection, disconnect any unwanted authorization there.'
      : 'The request may have expired or access may have been refused. If a fresh request also fails, ask your Shale administrator for help and share the reference below.';
  return { reference, detail: reason + recovery };
}
const restart = 'Return to the assistant and start a new connection request from the same saved setup.';
const failed = 'This authorization request is invalid, expired, or unavailable. Start again from your integration.';
export async function oauthRequest(token: string, path: string, body?: URLSearchParams, stage: OAuthStage = 'REQUEST'): Promise<unknown> {
  const controller = new AbortController();
  const deadline = window.setTimeout(() => controller.abort(), oauthRequestDeadline());
  let received = false;
  try {
    const response = await sessionFetch(token, `${apiBaseUrl()}${path}`, {
      method: body ? 'POST' : 'GET', credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer', cache: 'no-store',
      signal: controller.signal,
      headers: { Authorization: `Bearer ${token}`, Accept: 'application/json', ...(body ? { 'Content-Type': 'application/x-www-form-urlencoded' } : {}) },
      body: body?.toString(),
    });
    received = true;
    if (!response.ok) {
      const status = Number.isInteger(response.status) && response.status >= 100 && response.status <= 599 ? response.status : 0;
      response.dispose(); throw new OAuthRequestFailure(`${stage}_HTTP_${status}`);
    }
    return JSON.parse(await response.boundedText(16384)) as unknown;
  } catch (error) {
    if (error instanceof OAuthRequestFailure) throw error;
    throw new OAuthRequestFailure(`${stage}_${controller.signal.aborted ? 'TIMEOUT' : received ? 'INVALID_RESPONSE' : 'NETWORK'}`);
  } finally { window.clearTimeout(deadline); controller.abort(); }
}
const isDcr = (id: string | null) => !!id && /^dcr\.[0-9a-f]{64}$/.test(id);
export function callbackTarget(value: unknown, redirect: string | null, state: string | null, clientId: string | null = null): string {
  if (typeof value !== 'string' || !redirect || !state) throw new Error(failed);
  const url = new URL(value), target = new URL(redirect);
  if (target.protocol !== 'https:' && !(target.protocol === 'http:' && (['127.0.0.1', '[::1]'].includes(target.hostname) || (isDcr(clientId) && target.hostname === 'localhost' && !!target.port)))) throw new Error(failed);
  if (url.origin !== target.origin || url.pathname !== target.pathname || url.hash || url.username || url.password
      || url.searchParams.getAll('state').length !== 1 || url.searchParams.get('state') !== state) throw new Error(failed);
  return value;
}
export function OAuthConsent({ token, user, request, onComplete = url => window.location.replace(url) }:
  { token: string; user: AuthenticatedUser; request: string; onComplete?: (url: string) => void }) {
  const [consent, setConsent] = useState<Consent | null>(null);
  const [error, setError] = useState<ReturnType<typeof failureMessage> | null>(null);
  const [onboarding, setOnboarding] = useState<(Onboarding & { state: ApprovalNeeded }) | null>(null);
  const [tenantApproved, setTenantApproved] = useState(false);
  const [denied, setDenied] = useState(false);
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [expired, setExpired] = useState(false);
  const [theme] = useState(() => window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
  const submitting = useRef(false);
  const mounted = useRef(false);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);
  const sessionIsCurrent = captureSessionRequestGuard(token);
  const current = () => mounted.current && sessionIsCurrent();
  useEffect(() => {
    let active = true;
    setConsent(null); setOnboarding(null); setError(null); setExpired(false); setTenantApproved(false); setDenied(false);
    const params = new URLSearchParams(request);
    let stage: OAuthStage = 'REQUEST';
    void (async () => {
      if (!request || request.length > 16384) throw new Error(failed);
      if ((params.get('client_id')?.startsWith('https://') || isDcr(params.get('client_id')))) {
        const body = new URLSearchParams({ client_id: params.get('client_id')! });
        const scopes = (params.get('scope') ?? '').split(/\s+/).filter(Boolean);
        if (!scopes.length || scopes.some(scope => !permissions[scope])) throw new Error(failed);
        scopes.forEach(scope => body.append('scope', scope));
        stage = 'ONBOARDING';
        const approval = await oauthRequest(token, '/oauth/mcp/onboarding', body, stage) as Onboarding;
        if (!active || !current()) return;
        if (approval.client_id !== params.get('client_id') || approval.tenant !== user.shaleClientId || approval.user !== user.userId
            || typeof approval.admin !== 'boolean' || (approval.approval_lifetime !== undefined && !['TIMED', 'UNTIL_REVOKED'].includes(approval.approval_lifetime)) || !['PENDING', 'APPROVED', 'UNAPPROVED', 'APPROVAL_REVIEW_REQUIRED', 'PUBLICATION_REVIEW_REQUIRED'].includes(approval.state)) throw new Error(failed);
        if (approval.state !== 'APPROVED') { setOnboarding({ ...approval, state: approval.state }); return; }
        setTenantApproved(true);
      }
      stage = 'AUTHORIZE';
      const started = await oauthRequest(token, `/oauth/mcp/authorize?${params}`, undefined, stage) as { redirect?: unknown };
      if (!active || !current()) return;
      if (typeof started.redirect !== 'string') throw new Error(failed);
      const next = new URL(started.redirect, apiBaseUrl());
      if (next.origin !== new URL(apiBaseUrl()).origin || next.pathname !== '/oauth/mcp/consent') throw new Error(failed);
      stage = 'CONSENT';
      const details = await oauthRequest(token, next.pathname + next.search, undefined, stage) as Consent;
      if (!active || !current()) return;
      if (details.user !== user.userId || details.tenant !== user.shaleClientId || details.client_id !== params.get('client_id')
          || !details.state || !Array.isArray(details.scopes) || !details.scopes.length || details.scopes.some(scope => !permissions[scope])
          || (details.remembered_connection !== undefined && typeof details.remembered_connection !== 'boolean')
          || !Number.isFinite(Date.parse(details.intent_expires_at))) throw new Error(failed);
      setConsent(details);
      window.history.replaceState(window.history.state, '', window.location.pathname);
    })().catch(error => { if (active && current()) setError(failureMessage(error, stage)); });
    return () => { active = false; };
  }, [token, user.userId, user.shaleClientId, request, revision]);
  useEffect(() => {
    if (!consent) return;
    const remaining = Date.parse(consent.intent_expires_at) - Date.now();
    if (remaining <= 0) { setExpired(true); return; }
    const timer = window.setTimeout(() => setExpired(true), remaining);
    return () => window.clearTimeout(timer);
  }, [consent]);
  async function decideApplication(decision: 'APPROVE' | 'REVOKE' | 'DENY') {
    if (!onboarding?.admin || !onboarding.approval_id || !onboarding.approval_version || submitting.current || !current()) return;
    submitting.current = true; setBusy(true);
    try {
      const body = new URLSearchParams({ client_id: onboarding.client_id, approval_id: onboarding.approval_id,
        approval_version: onboarding.approval_version, decision });
      if (decision === 'APPROVE') (new URLSearchParams(request).get('scope') ?? '').split(/\s+/).filter(Boolean).forEach(scope => body.append('scope', scope));
      await oauthRequest(token, '/oauth/mcp/approval', body, 'APPROVAL');
      if (current()) setRevision(value => value + 1);
    } catch (error) { if (current()) setError(failureMessage(error, 'APPROVAL')); }
    finally { submitting.current = false; if (current()) setBusy(false); }
  }
  async function decide(approve: boolean) {
    if (!consent || expired || submitting.current || !current()) return;
    if (Date.parse(consent.intent_expires_at) <= Date.now()) { setExpired(true); return; }
    submitting.current = true; setBusy(true);
    try {
      const body = new URLSearchParams({ client_id: consent.client_id, state: consent.state });
      if (approve) consent.scopes.forEach(scope => body.append('scope', scope));
      const result = await oauthRequest(token, '/oauth/mcp/authorize', body, 'DECISION') as { redirect?: unknown };
      if (!current()) return;
      const params = new URLSearchParams(request);
      const target = callbackTarget(result.redirect, params.get('redirect_uri'), params.get('state'), consent.client_id);
      onComplete(target);
      if (!approve && new URL(target).searchParams.get('error') === 'access_denied') setDenied(true);
    } catch (error) { if (current()) setError(failureMessage(error, 'DECISION')); }
  }
  return <main className="login-page shale-foundation shale-presentation" data-theme={theme}><section className="login-panel oauth-panel settings-page" aria-labelledby="oauth-title">
    <PageHeader eyebrow="Shale" title="Connect an AI assistant" titleId="oauth-title" />
    {error ? <section className="oauth-step">
      <h2>Connection unsuccessful</h2>
      <Feedback kind="error">{error.detail} {restart} Reference: {error.reference}.</Feedback>
    </section> : denied ? <section className="oauth-step">
      <h2>Authorization denied</h2>
      <Feedback>You declined this request. To try again, return to the assistant and start a new connection request from the same saved setup.</Feedback>
    </section> : onboarding ? <section className="oauth-step">
      <h2>{approvalGuidance[onboarding.state].title}</h2>
      <p><strong>{onboarding.client_name}</strong></p>
      <p>{onboarding.admin && onboarding.state === 'PENDING'
        ? 'Review this application and the permissions below for your tenant.'
        : approvalGuidance[onboarding.state].next}</p>
      <h3>Requested permissions</h3>
      <ul>{(new URLSearchParams(request).get('scope') ?? '').split(/\s+/).filter(Boolean).map(scope => <li key={scope}>{permissions[scope]}</li>)}</ul>
      <p>Application ID: {onboarding.client_id}</p>
      <p>Each user must separately approve access to their own account.</p>
      {onboarding.admin && onboarding.approval_lifetime === 'UNTIL_REVOKED' &&
        <p>Tenant approval stays valid until an administrator revokes it. Personal connections expire after 30 days without successful tool use.</p>}
      {onboarding.state === 'APPROVAL_REVIEW_REQUIRED' && <Feedback>Replacing the approval disconnects existing connections. Users will need a new tenant approval and must grant personal access again.</Feedback>}
      {isDcr(onboarding.client_id) && <p>A new installation or setup can have a different application ID, even with the same name. Keep this setup while your administrator reviews it.</p>}
      <ToolbarActions>
        {onboarding.admin && onboarding.state === 'PENDING' && <ActionButton disabled={busy} onClick={() => void decideApplication('APPROVE')}>Approve tenant application</ActionButton>}
        {onboarding.admin && onboarding.state === 'APPROVAL_REVIEW_REQUIRED' &&
          <SecondaryButton disabled={busy} onClick={() => void decideApplication(onboarding.approval_state === 'PENDING' ? 'DENY' : 'REVOKE')}>Replace previous approval</SecondaryButton>}
        <SecondaryButton disabled={busy} onClick={() => setRevision(value => value + 1)}>Check approval</SecondaryButton>
      </ToolbarActions>
      {busy ? <LoadingState message="Saving tenant approval decision…" /> :
        <p>{!onboarding.admin && 'After your administrator approves, check approval here. '}If this request expires, start a new request from the same saved assistant setup.</p>}
    </section> : !consent ? <LoadingState message={oauthRequestDeadline() > OAUTH_REQUEST_TIMEOUT_MS
      ? 'Acceptance verification can take several minutes. Keep this window open.'
      : 'Verifying access can take up to a minute. Keep this window open.'} /> :
      <section className="oauth-step">
        {tenantApproved && <Feedback kind="success">Your tenant has already approved this application for the requested permissions.</Feedback>}
        <h2>{expired ? 'This request has expired' : 'Personal consent required'}</h2>
        <h3>{consent.client_name}</h3>
        <p>Approving as {user.displayName || user.email || `User ${user.userId}`} · User {consent.user} · Tenant {consent.tenant}</p>
        <p>Application ID: {consent.client_id}</p>
        <h3>Requested permissions</h3><ul>{consent.scopes.map(scope => <li key={scope}>{permissions[scope]}</li>)}</ul>
        <p>{consent.notice}</p>{!consent.remembered_connection && <p>Access ends: {new Date(consent.expires_at).toLocaleString()}</p>}
        <p>Decide before: {new Date(consent.intent_expires_at).toLocaleString()}</p>
        {expired ? <Feedback kind="error">{restart}</Feedback> : <p>Choose whether to give this assistant the listed access to your Shale account. If you deny access, the assistant will receive a denial.</p>}
        <ToolbarActions>
          <SecondaryButton disabled={busy || expired} onClick={() => void decide(false)}>Deny</SecondaryButton>
          <ActionButton disabled={busy || expired} onClick={() => void decide(true)}>Approve access</ActionButton>
        </ToolbarActions>
        {busy && <LoadingState message="Returning your decision to the assistant…" />}
      </section>}
  </section></main>;
}
