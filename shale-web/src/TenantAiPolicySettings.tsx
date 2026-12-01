import { useEffect, useRef, useState } from 'react';
import { ApiError, tenantAiPolicy } from './api';
import type { TenantAiPolicy } from './api';
import { Button, Feedback, LoadingState, StatusPill, ToolbarActions } from './ui/primitives';

export function TenantAiPolicySettings({ accessToken }: { accessToken: string }) {
  const [policy, setPolicy] = useState<TenantAiPolicy | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const controller = useRef<AbortController | null>(null);
  const pending = useRef(false);

  async function update(current: AbortController, expected?: TenantAiPolicy) {
    if (pending.current) return;
    pending.current = true;
    setBusy(true);
    setError('');
    try {
      const result = await tenantAiPolicy(accessToken, current.signal, expected);
      if (current.signal.aborted) return;
      setPolicy(result);
      setConfirmed(Boolean(expected && result?.enabled));
    } catch (failure) {
      if (current.signal.aborted) return;
      setPolicy(null);
      setConfirmed(false);
      setError(expected
        ? failure instanceof ApiError && failure.status === 409
          ? 'The tenant policy changed. Check its status before making another change.'
          : 'Enablement could not be confirmed. Check the current status before trying again.'
        : 'Tenant AI connection settings are unavailable.');
    } finally {
      if (!current.signal.aborted) {
        pending.current = false;
        setBusy(false);
      }
    }
  }

  useEffect(() => {
    const current = new AbortController();
    controller.current = current;
    pending.current = false;
    setPolicy(null);
    setConfirmed(false);
    void update(current);
    return () => current.abort();
  }, [accessToken]);

  if (!policy && !error && !busy) return null;
  return <section className="settings-subcard" aria-labelledby="tenant-ai-policy-title">
    <h3 id="tenant-ai-policy-title">Tenant AI connections</h3>
    {policy && <>
      <StatusPill tone={policy.enabled ? 'success' : 'neutral'}>
        {policy.enabled ? 'Enabled for this tenant' : 'Disabled for this tenant'}
      </StatusPill>
      <p>Each AI application needs tenant approval. Employees then authorize their own connections.</p>
    </>}
    {busy && <LoadingState message={policy ? 'Enabling AI connections…' : 'Checking tenant AI settings…'} />}
    {confirmed && <Feedback kind="success">AI connections are enabled for this tenant.</Feedback>}
    {error && <Feedback kind="error">{error}</Feedback>}
    {(!policy?.enabled && (policy || error)) && <ToolbarActions>
      <Button purpose={policy ? 'primary' : 'secondary'} disabled={busy} onClick={() => {
        if (controller.current) void update(controller.current, policy ?? undefined);
      }}>{policy ? 'Enable AI connections' : 'Check current status'}</Button>
    </ToolbarActions>}
  </section>;
}
