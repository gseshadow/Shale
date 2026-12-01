import { afterEach,beforeEach,expect,it,vi } from 'vitest';
import { listRememberedConnections,disconnectRememberedConnection,tenantAiPolicy } from './api';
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

it('sends only the inspected row version when explicitly enabling the tenant policy', async () => {
 const disabled = {enabled:false,rowVersion:'0000000000000001'};
 const enabled = {enabled:true,rowVersion:'0000000000000002'};
 const request = vi.fn().mockResolvedValueOnce(Response.json(disabled)).mockResolvedValueOnce(Response.json(enabled));
 vi.stubGlobal('fetch', request);
 const signal = new AbortController().signal;
 await expect(tenantAiPolicy('synthetic', signal)).resolves.toEqual(disabled);
 await expect(tenantAiPolicy('synthetic', signal, disabled)).resolves.toEqual(enabled);
 expect(request.mock.calls[0][0]).toMatch(/\/api\/settings\/ai-connections$/);
 const [url, init] = request.mock.calls[1];
 expect(url).toMatch(/\/api\/settings\/ai-connections\/enable$/);
 expect(init.method).toBe('POST');
 expect(init.headers.Authorization).toBe('Bearer synthetic');
 expect(JSON.parse(init.body)).toEqual({rowVersion:disabled.rowVersion});
});
