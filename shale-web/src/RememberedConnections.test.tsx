import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { RememberedConnections } from './RememberedConnections';
import * as api from './api';
vi.mock('./api', () => ({ listRememberedConnections: vi.fn(), disconnectRememberedConnection: vi.fn() }));
const row = { connectionId:'11111111-1111-4111-8111-111111111111', clientName:'Hermes',scopeMask:3,consentedAt:'2026-11-01T00:00:00Z',lastUsedAt:null,idleExpiresAt:'2026-12-01T00:00:00Z',state:'CONNECTED' as const };
beforeEach(() => vi.resetAllMocks());
afterEach(() => { cleanup(); vi.unstubAllGlobals(); });

it.each([false, true])('shows the canonical URL and role-appropriate guidance, administrator=%s', async isAdmin => {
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
 await screen.findByText('DISCONNECTED');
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
