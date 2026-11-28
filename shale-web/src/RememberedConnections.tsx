import { useEffect, useRef, useState } from 'react';
import { listRememberedConnections, disconnectRememberedConnection } from './api';
import type { RememberedConnection } from './api';

export function RememberedConnections({ accessToken }: { accessToken: string | null }) {
  const [rows,setRows] = useState<RememberedConnection[] | null>(null);
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState<string | null>(null);
  const controller = useRef<AbortController | null>(null);
  useEffect(() => {
    const current = new AbortController(); controller.current = current;
    setRows(null); setBusy(false); setError(null);
    return () => { current.abort(); };
  },[accessToken]);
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
  return <section className="settings-card">
    <h2>Connected apps</h2>
    <p>Apps stay connected until 30 days without successful tool use. Signing out of Shale does not disconnect them.</p>
    <button type="button" disabled={busy || !accessToken} onClick={() => void perform()}>Reload connections</button>
    {busy && <p role="status">Checking connections…</p>}
    {error && <p className="status error" role="alert">{error}</p>}
    {rows?.length === 0 && <p>No connected apps.</p>}
    {rows?.map(row => <div className="settings-subcard" key={row.connectionId}>
      <h3>{row.clientName}</h3><p>{row.state}</p>
      <p>Last used: {row.lastUsedAt ? new Date(row.lastUsedAt).toLocaleString() : 'Not yet used'}</p>
      <p>Inactivity deadline: {new Date(row.idleExpiresAt).toLocaleString()}</p>
      {row.state === 'CONNECTED' && <button type="button" disabled={busy} onClick={() => void perform(row.connectionId)}>Disconnect {row.clientName}</button>}
    </div>)}
  </section>;
}
