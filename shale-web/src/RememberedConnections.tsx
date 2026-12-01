import { useEffect, useRef, useState } from 'react';
import { listRememberedConnections, disconnectRememberedConnection } from './api';
import type { RememberedConnection } from './api';
import { Button, EmptyState, Feedback, Field, LoadingState, ToolbarActions } from './ui/primitives';

const MCP_URL = 'https://api.myshale.com/mcp';

export function RememberedConnections({ accessToken, isAdmin = false }: { accessToken: string | null; isAdmin?: boolean }) {
  const [rows,setRows] = useState<RememberedConnection[] | null>(null);
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState<string | null>(null);
  const [copyStatus, setCopyStatus] = useState<'copied' | 'manual' | null>(null);
  const urlField = useRef<HTMLInputElement>(null);
  const controller = useRef<AbortController | null>(null);
  useEffect(() => {
    const current = new AbortController(); controller.current = current;
    setRows(null); setBusy(false); setError(null);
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
  async function perform(id?: string) {
    const current = controller.current;
    if (!accessToken || !current || busy) return;
    setBusy(true); setError(null);
    try {
      if (id) await disconnectRememberedConnection(accessToken,id,current.signal);
      const result = await listRememberedConnections(accessToken,current.signal);
      if (!current.signal.aborted) setRows(result);
    } catch {
      if (!current.signal.aborted) setError(id
        ? 'Disconnect could not be confirmed. Reload connections to check its status.'
        : 'Connected apps could not be loaded.');
    } finally { if (!current.signal.aborted) setBusy(false); }
  }
  return <section className="settings-card" aria-labelledby="connected-apps-title">
    <h2 id="connected-apps-title">Connected apps</h2>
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
    <h3>Manage your connections</h3>
    <p>Removing the connection in your assistant only removes it there. To revoke future access to Shale, select <strong>Disconnect</strong> below.</p>
    <p>Connections expire after 30 days without successful tool use. Signing out of Shale leaves connections active.</p>
    <ToolbarActions><Button disabled={busy || !accessToken} onClick={() => void perform()}>Reload connections</Button></ToolbarActions>
    {busy && <LoadingState message="Checking connections…" />}
    {error && <Feedback kind="error">{error}</Feedback>}
    {rows?.length === 0 && <EmptyState message="No connected apps." />}
    {rows?.map(row => <div className="settings-subcard" key={row.connectionId}>
      <h3>{row.clientName}</h3><p>{row.state}</p>
      <p>Last used: {row.lastUsedAt ? new Date(row.lastUsedAt).toLocaleString() : 'Not yet used'}</p>
      <p>Inactivity deadline: {new Date(row.idleExpiresAt).toLocaleString()}</p>
      {row.state === 'CONNECTED' && <ToolbarActions><Button purpose="danger" disabled={busy} onClick={() => void perform(row.connectionId)}>Disconnect {row.clientName}</Button></ToolbarActions>}
    </div>)}
  </section>;
}
