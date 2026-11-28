import { afterEach,beforeEach,expect,it,vi } from 'vitest';
import { listRememberedConnections,disconnectRememberedConnection } from './api';
import { bindSessionRequests } from './sessionRequests';
let release:()=>void;
beforeEach(()=>{release=bindSessionRequests('synthetic',()=>true,()=>{});});
afterEach(()=>{release();vi.unstubAllGlobals();});
it('uses only the current bearer and server-owned connection id',async()=>{
 const fetch=vi.fn().mockResolvedValue(new Response('[]',{status:200,headers:{'Content-Type':'application/json'}}));vi.stubGlobal('fetch',fetch);
 await expect(listRememberedConnections('synthetic',new AbortController().signal)).resolves.toEqual([]);
 const [url,init]=fetch.mock.calls[0];expect(String(url)).toMatch(/\/api\/mcp\/connections$/);expect(init.headers.Authorization).toBe('Bearer synthetic');expect(init.body).toBeUndefined();
 fetch.mockResolvedValue(new Response(null,{status:204}));
 await disconnectRememberedConnection('synthetic','11111111-1111-4111-8111-111111111111',new AbortController().signal);
 expect(fetch.mock.calls[1][1].method).toBe('POST');expect(fetch.mock.calls[1][1].body).toBeUndefined();
});
it.each([{},[{connectionId:'bad'}],Array(101).fill({})])('rejects unusable connection inventories',async body=>{
 vi.stubGlobal('fetch',vi.fn().mockResolvedValue(new Response(JSON.stringify(body),{status:200})));
 await expect(listRememberedConnections('synthetic',new AbortController().signal)).rejects.toThrow('unusable');
});
it('requires exact disconnect acknowledgement and does not expose raw errors',async()=>{
 vi.stubGlobal('fetch',vi.fn().mockResolvedValue(new Response('synthetic-private-sql',{status:500})));
 await expect(disconnectRememberedConnection('synthetic','11111111-1111-4111-8111-111111111111',new AbortController().signal)).rejects.toThrow('could not be confirmed');
});
