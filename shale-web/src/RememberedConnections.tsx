import { useEffect, useRef, useState } from 'react';
import { listRememberedConnections, disconnectRememberedConnection } from './api';
import type { RememberedConnection } from './api';
import { TenantAiPolicySettings } from './TenantAiPolicySettings';
import { Button, EmptyState, EntityCard, EntityList, Feedback, Field, LoadingState, MetadataGrid, MetadataRow, StatusPill, ToolbarActions } from './ui/primitives';

const MCP_URL = 'https://api.myshale.com/mcp';
export const CONNECTED_APPS_ANCHOR = 'connected-apps';
const connectionStates = {
  CONNECTED: { label: 'Active', tone: 'success', detail: 'This connection can use its granted permissions while your Shale access allows it.' },
  UNAVAILABLE: { label: 'Unavailable', tone: 'warning', detail: 'Shale could not confirm this saved authorization is current. You can still disconnect it here.' },
  DISCONNECTED: { label: 'Disconnected', tone: 'neutral', detail: 'This authorization has been revoked. Start a new connection from the assistant to grant access again.' },
  EXPIRED: { label: 'Expired', tone: 'warning', detail: 'This authorization has ended. Start a new connection from the assistant if you still need access.' },
} as const;
const connectionPermissions = [
  { bit: 1, scope: 'cases.search', description: 'Search cases and read limited case summaries' },
  { bit: 2, scope: 'cases.overview.read', description: 'Read limited case overviews' },
] as const;

export function RememberedConnections({ accessToken, isAdmin = false }: { accessToken: string | null; isAdmin?: boolean }) {
  const [rows,setRows] = useState<RememberedConnection[] | null>(null);
  const [busy,setBusy] = useState<'load' | 'disconnect' | null>(null);
  const [error,setError] = useState<string | null>(null);
  const [confirmation, setConfirmation] = useState('');
  const [copyStatus, setCopyStatus] = useState<'copied' | 'manual' | null>(null);
  const urlField = useRef<HTMLInputElement>(null);
  const controller = useRef<AbortController | null>(null);
  const inFlight = useRef(false);
  useEffect(() => {
    const current = new AbortController(); controller.current = current;
    inFlight.current = false;
    setRows(null); setBusy(null); setError(null); setConfirmation('');
    return () => { current.abort(); };
  },[accessToken]);
  async function copyUrl() {
    try {
      await navigator.clipboard.writeText(MCP_URL);
      setCopyStatus('copied');
    } catch {
      urlField.current?.focus();
      urlField.current?.select();
      setCopyStatus('manual');
    }
  }
  async function perform(connection?: RememberedConnection) {
    const current = controller.current;
    if (!accessToken || !current || inFlight.current) return;
    inFlight.current = true;
    setBusy(connection ? 'disconnect' : 'load');
    setError(null); setConfirmation('');
    let reading = !connection;
    try {
      if (connection) {
        await disconnectRememberedConnection(accessToken, connection.connectionId, current.signal);
        if (current.signal.aborted) return;
        setRows(previous => previous && previous.map(row => row.connectionId === connection.connectionId
          ? { ...row, state: 'DISCONNECTED' } : row));
        setConfirmation(`${connection.clientName} is disconnected. This authorization no longer grants future access to Shale.`);
        reading = true;
      }
      const result = await listRememberedConnections(accessToken, current.signal);
      if (!current.signal.aborted) setRows(result);
    } catch (failure) {
      if (current.signal.aborted) return;
      setRows(null);
      const network = failure instanceof TypeError;
      if (reading) {
        setError(network ? 'The network connection was interrupted. Reload connections when you’re back online.'
          : 'Connected apps are unavailable. Reload connections to try again.');
      } else {
        setError(`${network ? 'The network connection was interrupted. ' : ''}Disconnect could not be confirmed. Reload connections to check its status before trying again.`);
      }
    } finally {
      if (!current.signal.aborted) {
        inFlight.current = false;
        setBusy(null);
      }
    }
  }
  return <section className="settings-card" aria-labelledby={CONNECTED_APPS_ANCHOR}>
    <h2 id={CONNECTED_APPS_ANCHOR} tabIndex={-1}>Connected apps</h2>
    {isAdmin && accessToken && <TenantAiPolicySettings accessToken={accessToken} />}
    <p>Removing the connection in your assistant only removes it there. To revoke future access to Shale, select <strong>Disconnect</strong> below.</p>
    <p>Remembered connections expire after 30 days without successful tool use. Signing out of Shale leaves them active.</p>
    <ToolbarActions><Button disabled={!!busy || !accessToken} onClick={() => void perform()}>Reload connections</Button></ToolbarActions>
    {busy && <LoadingState message={busy === 'disconnect' ? 'Disconnecting and checking connections…' : 'Checking connections…'} />}
    {confirmation && <Feedback kind="success">{confirmation}</Feedback>}
    {error && <Feedback kind="error">{error}</Feedback>}
    {rows?.length === 0 && <EmptyState message="No remembered apps are listed for this Shale account." />}
    {!!rows?.length && <EntityList ariaLabel="Your remembered AI connections">
      {rows.map(row => {
        const status = connectionStates[row.state];
        return <EntityCard key={row.connectionId} title={row.clientName}
          badges={<StatusPill tone={status.tone}>{status.label}</StatusPill>} subtitle={status.detail}
          metadata={<>
            <MetadataGrid>
              <MetadataRow label="Personal consent granted" value={<time dateTime={row.consentedAt}>{new Date(row.consentedAt).toLocaleString()}</time>} />
              <MetadataRow label="Last successful use" value={row.lastUsedAt
                ? <time dateTime={row.lastUsedAt}>{new Date(row.lastUsedAt).toLocaleString()}</time> : 'No successful use yet'} />
              <MetadataRow label="Inactivity deadline" value={<time dateTime={row.idleExpiresAt}>{new Date(row.idleExpiresAt).toLocaleString()}</time>} />
            </MetadataGrid>
            <div className="connection-permissions">
              <strong>Granted permissions</strong>
              <ul>{connectionPermissions.filter(permission => (row.scopeMask & permission.bit) !== 0).map(permission =>
                <li key={permission.scope}>{permission.description} <small>({permission.scope})</small></li>)}</ul>
            </div>
          </>}
          actions={row.state !== 'DISCONNECTED' && <Button purpose="danger" disabled={!!busy}
            onClick={() => void perform(row)}>Disconnect {row.clientName}</Button>} />;
      })}
    </EntityList>}
    <section className="settings-subcard connected-apps-guide">
      <h3>Connect an AI assistant</h3>
      <Field label="Shale MCP server URL" readOnly value={MCP_URL} ref={urlField} />
      <ToolbarActions><Button onClick={() => void copyUrl()}>Copy Shale URL</Button></ToolbarActions>
      <div role="status" aria-atomic="true">{copyStatus === 'copied' ? 'Shale URL copied.' :
        copyStatus === 'manual' ? 'Copy the selected URL using your device’s copy command.' : ''}</div>
      <ol>
        <li>In your organization’s approved assistant, add a remote MCP server. Paste the Shale URL and choose OAuth if prompted.</li>
        <li>Sign in to Shale. If tenant approval is pending, contact your Shale administrator, then select <strong>Check approval</strong>.</li>
        <li>Review the requested permissions and decide whether to approve personal access. Keep the saved setup in your assistant for future use.</li>
      </ol>
      {isAdmin && <p><strong>For Shale administrators.</strong> Confirm your tenant allows this assistant, start the connection, verify the application ID and permissions, and approve it for the tenant if eligible. Your own personal consent is a separate step. Ask employees to connect with their own Shale accounts.</p>}
      <p>Some assistants also require setup by their own workspace administrator.</p>
    </section>
  </section>;
}
