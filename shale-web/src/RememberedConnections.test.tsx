import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { RememberedConnections } from './RememberedConnections';
import * as api from './api';
vi.mock('./api', () => ({ listRememberedConnections: vi.fn(), disconnectRememberedConnection: vi.fn(), tenantAiPolicy: vi.fn(), ApiError: class extends Error {} }));
const row = { connectionId:'11111111-1111-4111-8111-111111111111', clientName:'Hermes',scopeMask:3,consentedAt:'2026-11-01T00:00:00Z',lastUsedAt:null,idleExpiresAt:'2026-12-01T00:00:00Z',state:'CONNECTED' as const };
beforeEach(() => vi.resetAllMocks());
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

it.each([false, true])('shows the canonical URL and role-appropriate guidance, administrator=%s', async isAdmin => {
  vi.mocked(api.tenantAiPolicy).mockResolvedValue(null);
  const writeText = vi.fn().mockResolvedValue(undefined);
  vi.stubGlobal('navigator', { clipboard: { writeText } });
  render(<RememberedConnections accessToken="synthetic" isAdmin={isAdmin} />);
  const field = screen.getByRole<HTMLInputElement>('textbox', { name: 'Shale MCP server URL' });
  expect(field.value).toBe('https://api.myshale.com/mcp');
  expect(field.readOnly).toBe(true);
  expect(screen.getByText(/To revoke future access to Shale/)).toBeTruthy();
  expect(screen.getByText(/workspace administrator/)).toBeTruthy();
  expect(Boolean(screen.queryByText('For Shale administrators.'))).toBe(isAdmin);
  fireEvent.click(screen.getByRole('button', { name: 'Copy Shale URL' }));
  await screen.findByText('Shale URL copied.');
  expect(writeText).toHaveBeenCalledExactlyOnceWith(field.value);
  expect(api.tenantAiPolicy).toHaveBeenCalledTimes(isAdmin ? 1 : 0);
  expect(api.listRememberedConnections).not.toHaveBeenCalled();
  expect(api.disconnectRememberedConnection).not.toHaveBeenCalled();
});

it('selects the canonical URL and gives manual copy instructions when clipboard access fails', async () => {
  vi.stubGlobal('navigator', { clipboard: { writeText: vi.fn().mockRejectedValue(new Error('blocked')) } });
  render(<RememberedConnections accessToken="synthetic" />);
  fireEvent.click(screen.getByRole('button', { name: 'Copy Shale URL' }));
  await screen.findByText(/Copy the selected URL/);
  const field = screen.getByRole<HTMLInputElement>('textbox', { name: 'Shale MCP server URL' });
  expect(document.activeElement).toBe(field);
  expect(field.selectionStart).toBe(0);
  expect(field.selectionEnd).toBe(field.value.length);
  expect(screen.queryByText('Shale URL copied.')).toBeNull();
});
it('loads only on request and disconnects only after a separate explicit click', async () => {
 vi.mocked(api.listRememberedConnections).mockResolvedValue([row]);
 vi.mocked(api.disconnectRememberedConnection).mockResolvedValue();
 render(<RememberedConnections accessToken="synthetic" />);
 expect(api.listRememberedConnections).not.toHaveBeenCalled();
 fireEvent.click(screen.getByRole('button',{name:'Reload connections'}));
 await screen.findByRole('button',{name:'Disconnect Hermes'});
 expect(api.disconnectRememberedConnection).not.toHaveBeenCalled();
 vi.mocked(api.listRememberedConnections).mockResolvedValue([{...row,state:'DISCONNECTED'}]);
 fireEvent.click(screen.getByRole('button',{name:'Disconnect Hermes'}));
 await screen.findByText('Disconnected', { exact: true });
 expect(screen.getByText(/Hermes is disconnected/).getAttribute('role')).toBe('status');
 expect(api.disconnectRememberedConnection).toHaveBeenCalledWith('synthetic',row.connectionId,expect.any(AbortSignal));
 expect(screen.queryByRole('button',{name:'Disconnect Hermes'})).toBeNull();
});
it('reports an uncertain disconnect without claiming success or retrying', async () => {
 vi.mocked(api.listRememberedConnections).mockResolvedValue([row]);
 vi.mocked(api.disconnectRememberedConnection).mockRejectedValue(new Error('synthetic private detail'));
 render(<RememberedConnections accessToken="synthetic" />);
 fireEvent.click(screen.getByRole('button',{name:'Reload connections'}));
 fireEvent.click(await screen.findByRole('button',{name:'Disconnect Hermes'}));
 expect((await screen.findByRole('alert')).textContent).toContain('could not be confirmed');
 expect(screen.queryByText('synthetic private detail')).toBeNull();
 expect(api.disconnectRememberedConnection).toHaveBeenCalledTimes(1);
 expect(api.listRememberedConnections).toHaveBeenCalledTimes(1);
 expect(screen.queryByRole('button',{name:'Disconnect Hermes'})).toBeNull();
 vi.mocked(api.listRememberedConnections).mockResolvedValue([{...row, state:'DISCONNECTED'}]);
 fireEvent.click(screen.getByRole('button',{name:'Reload connections'}));
 await screen.findByText('Disconnected', { exact: true });
 expect(api.disconnectRememberedConnection).toHaveBeenCalledTimes(1);
});

it('shows each connection’s authoritative consent, granted scopes, last use and status', async () => {
  const lastUsedAt = '2026-11-15T16:00:00Z';
  vi.mocked(api.listRememberedConnections).mockResolvedValue([
    {...row, scopeMask:1, lastUsedAt},
    {...row, connectionId:'22222222-2222-4222-8222-222222222222', clientName:'Expired App', scopeMask:2, state:'EXPIRED'},
    {...row, connectionId:'33333333-3333-4333-8333-333333333333', clientName:'Revoked App', state:'DISCONNECTED'},
  ]);
  render(<RememberedConnections accessToken="synthetic" />);
  fireEvent.click(screen.getByRole('button', {name:'Reload connections'}));
  const [active, expired, revoked] = within(await screen.findByRole('list', {name:'Your remembered AI connections'})).getAllByRole('listitem').filter(item => item.tagName === 'ARTICLE').map(item => within(item));
  expect(active.getByText('Active', {exact:true})).toBeTruthy();
  expect(active.getByText(new Date(row.consentedAt).toLocaleString()).getAttribute('datetime')).toBe(row.consentedAt);
  expect(active.getByText(new Date(lastUsedAt).toLocaleString()).getAttribute('datetime')).toBe(lastUsedAt);
  expect(active.getByText(new Date(row.idleExpiresAt).toLocaleString()).getAttribute('datetime')).toBe(row.idleExpiresAt);
  expect(active.getByText('(cases.search)')).toBeTruthy();
  expect(active.queryByText('(cases.overview.read)')).toBeNull();
  expect(active.getByRole('button', {name:'Disconnect Hermes'})).toBeTruthy();
  expect(expired.getByText('Expired', {exact:true})).toBeTruthy();
  expect(expired.getByText('(cases.overview.read)')).toBeTruthy();
  expect(expired.queryByText('(cases.search)')).toBeNull();
  expect(expired.getByText('No successful use yet')).toBeTruthy();
  expect(expired.getByRole('button', {name:'Disconnect Expired App'})).toBeTruthy();
  expect(revoked.getByText('Disconnected', {exact:true})).toBeTruthy();
  expect(revoked.getByText('(cases.search)')).toBeTruthy();
  expect(revoked.getByText('(cases.overview.read)')).toBeTruthy();
  expect(revoked.queryByRole('button')).toBeNull();
});

it('allows the owner to disconnect a saved connection that cannot currently use its permission', async () => {
  vi.mocked(api.listRememberedConnections).mockResolvedValueOnce([{...row,state:'UNAVAILABLE'}])
    .mockResolvedValueOnce([{...row,state:'DISCONNECTED'}]);
  vi.mocked(api.disconnectRememberedConnection).mockResolvedValue();
  render(<RememberedConnections accessToken="synthetic" />);
  fireEvent.click(screen.getByRole('button', {name:'Reload connections'}));
  expect(await screen.findByText('Unavailable', {exact:true})).toBeTruthy();
  fireEvent.click(screen.getByRole('button', {name:'Disconnect Hermes'}));
  expect(await screen.findByText(/Hermes is disconnected/)).toBeTruthy();
  expect(api.disconnectRememberedConnection).toHaveBeenCalledWith('synthetic',row.connectionId,expect.any(AbortSignal));
});

it('keeps confirmed revocation distinct from a network interruption during readback', async () => {
  vi.mocked(api.listRememberedConnections).mockResolvedValueOnce([row]).mockRejectedValueOnce(new TypeError('interrupted'));
  vi.mocked(api.disconnectRememberedConnection).mockResolvedValue();
  render(<RememberedConnections accessToken="synthetic" />);
  fireEvent.click(screen.getByRole('button', {name:'Reload connections'}));
  const disconnect = await screen.findByRole('button', {name:'Disconnect Hermes'});
  fireEvent.click(disconnect);
  fireEvent.click(disconnect);
  expect((await screen.findByRole('alert')).textContent).toContain('network connection was interrupted');
  expect(screen.getByText(/Hermes is disconnected/).getAttribute('role')).toBe('status');
  expect(screen.queryByRole('button', {name:'Disconnect Hermes'})).toBeNull();
  expect(api.disconnectRememberedConnection).toHaveBeenCalledTimes(1);
});

it('clears the active action after confirmed disconnection while readback is still pending', async () => {
  let finishReadback!: (rows: api.RememberedConnection[]) => void;
  vi.mocked(api.listRememberedConnections).mockResolvedValueOnce([row])
    .mockImplementationOnce(() => new Promise(resolve => { finishReadback = resolve; }));
  vi.mocked(api.disconnectRememberedConnection).mockResolvedValue();
  render(<RememberedConnections accessToken="synthetic" />);
  fireEvent.click(screen.getByRole('button', {name:'Reload connections'}));
  fireEvent.click(await screen.findByRole('button', {name:'Disconnect Hermes'}));
  await screen.findByText('Disconnected', {exact:true});
  expect(screen.queryByRole('button', {name:'Disconnect Hermes'})).toBeNull();
  expect(screen.getByText(/Hermes is disconnected/)).toBeTruthy();
  await act(async () => finishReadback([{...row, state:'DISCONNECTED'}]));
});

it('reports a lost disconnect response as uncertain without confirming or replaying it', async () => {
  vi.mocked(api.listRememberedConnections).mockResolvedValue([row]);
  vi.mocked(api.disconnectRememberedConnection).mockRejectedValue(new TypeError('network dropped after request'));
  render(<RememberedConnections accessToken="synthetic" />);
  fireEvent.click(screen.getByRole('button', {name:'Reload connections'}));
  fireEvent.click(await screen.findByRole('button', {name:'Disconnect Hermes'}));
  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain('network connection was interrupted');
  expect(alert.textContent).toContain('Disconnect could not be confirmed');
  expect(screen.queryByText(/Hermes is disconnected/)).toBeNull();
  expect(api.disconnectRememberedConnection).toHaveBeenCalledTimes(1);
  expect(api.listRememberedConnections).toHaveBeenCalledTimes(1);
});
it('discards an old owner response after session replacement', async () => {
 let resolve!: (value:typeof row[])=>void;
 vi.mocked(api.listRememberedConnections).mockImplementation(()=>new Promise(done=>{resolve=done;}));
 const view=render(<RememberedConnections accessToken="old" />);
 fireEvent.click(screen.getByRole('button',{name:'Reload connections'}));
 const signal=vi.mocked(api.listRememberedConnections).mock.calls[0][1];
 view.rerender(<RememberedConnections accessToken="new" />);
 resolve([row]);await waitFor(()=>expect(signal.aborted).toBe(true));
 expect(screen.queryByRole('button',{name:'Disconnect Hermes'})).toBeNull();
});

it('requires an explicit administrator action and submits the inspected policy version', async () => {
  const disabled = { enabled: false, rowVersion: '0000000000000001' };
  vi.mocked(api.tenantAiPolicy).mockResolvedValueOnce(disabled)
    .mockResolvedValueOnce({ enabled: true, rowVersion: '0000000000000002' });
  render(<RememberedConnections accessToken="synthetic" isAdmin />);
  const enable = await screen.findByRole('button', { name: 'Enable AI connections' });
  expect(api.tenantAiPolicy).toHaveBeenCalledTimes(1);
  fireEvent.click(enable);
  fireEvent.click(enable);
  await screen.findByText('AI connections are enabled for this tenant.');
  expect(api.tenantAiPolicy).toHaveBeenCalledTimes(2);
  expect(api.tenantAiPolicy).toHaveBeenLastCalledWith('synthetic', expect.any(AbortSignal), disabled);
  expect(screen.queryByRole('button', { name: 'Enable AI connections' })).toBeNull();
});

it('checks the authoritative state after an uncertain result without replaying enable', async () => {
  vi.mocked(api.tenantAiPolicy).mockResolvedValueOnce({ enabled: false, rowVersion: null })
    .mockRejectedValueOnce(new TypeError('synthetic interrupted response'))
    .mockResolvedValueOnce({ enabled: true, rowVersion: '0000000000000002' });
  render(<RememberedConnections accessToken="synthetic" isAdmin />);
  fireEvent.click(await screen.findByRole('button', { name: 'Enable AI connections' }));
  expect((await screen.findByRole('alert')).textContent).toContain('Enablement could not be confirmed');
  expect(api.tenantAiPolicy).toHaveBeenCalledTimes(2);
  fireEvent.click(screen.getByRole('button', { name: 'Check current status' }));
  await screen.findByText('Enabled for this tenant');
  expect(api.tenantAiPolicy).toHaveBeenLastCalledWith('synthetic', expect.any(AbortSignal), undefined);
});
