"""Study-only diagnostics. All engine processes/transports are mocked."""
import asyncio, importlib.util, json
from pathlib import Path
from unittest.mock import AsyncMock, MagicMock, patch
p=Path(__file__).parent / 'baseline-source/chess-uci-server/chess.py'
spec=importlib.util.spec_from_file_location('studied_server',p)
s=importlib.util.module_from_spec(spec);spec.loader.exec_module(s)
results={}
def writer():
 w=MagicMock();w.get_extra_info.return_value=('127.0.0.1',10000);w.drain=AsyncMock();w.wait_closed=AsyncMock();w.is_closing.return_value=False;return w
def proc():
 p=MagicMock();p.returncode=None;p.stdin.drain=AsyncMock();p.wait=AsyncMock(return_value=0);p.stdout=asyncio.StreamReader();p.stdout.feed_data(b'uciok\n');return p
cfg={'enable_trusted_sources':False,'auth_method':'none','auth_token':'','psk_key':'','session_keepalive_timeout':0,'heartbeat_time':999,'inactivity_timeout':900,'info_throttle_ms':0,'enable_uci_log':False,'detailed_log_verbosity':False}
async def settle(tasks):
 for t in tasks:t.cancel()
 await asyncio.gather(*tasks,return_exceptions=True)
async def main():
 s.MAX_CONNECTIONS=1;s.ALL_ENGINES={};s.CUSTOM_VARIABLES={}
 made=[]
 async def spawn(*a,**k):p=proc();made.append(p);return p
 with patch.object(s.asyncio,'create_subprocess_exec',side_effect=spawn):
  tasks=[asyncio.create_task(s.client_handler(asyncio.StreamReader(),writer(),'/mock/engine','','Mock',dict(cfg),None)) for _ in range(2)]
  await asyncio.sleep(.03)
  results['connection_limit']={'configured':1,'mocked_engine_processes_created':len(made),'handlers_alive':sum(not t.done() for t in tasks)}
  await settle(tasks)
 r=asyncio.StreamReader();r.feed_eof();w=writer()
 with patch.object(s.asyncio,'create_subprocess_exec',side_effect=spawn):
  t=asyncio.create_task(s.client_handler(r,w,'/mock/engine','','Mock',dict(cfg),None));await asyncio.sleep(.03)
  results['client_eof_cleanup']={'handler_still_pending':not t.done(),'writer_close_calls_before_cancellation':w.close.call_count}
  await settle([t])
 m=s.SessionManager();created=[]
 async def delayed_spawn(*a,**k):
  await asyncio.sleep(.01);p=proc();created.append(p);return p
 with patch.object(s.asyncio,'create_subprocess_exec',side_effect=delayed_spawn):
  a,b=await asyncio.gather(m.get_or_create('Mock','/mock/engine',cfg),m.get_or_create('Mock','/mock/engine',cfg))
  results['concurrent_session_creation']={'created':len(created),'registered':len(m._sessions),'same_process':a[0] is b[0]}
 m=s.SessionManager()
 with patch.object(s.asyncio,'create_subprocess_exec',side_effect=delayed_spawn):
  a=await m.get_or_create('Mock','/mock/engine',cfg);b=await m.get_or_create('Mock','/mock/engine',cfg)
  results['active_session_reattachment']={'second_request_reattached_without_release':b[1],'same_process':a[0] is b[0]}
 token='SYNTHETIC-STUDY-CREDENTIAL-123456789'
 r=asyncio.StreamReader();r.feed_data(('AUTH '+token+'\n').encode());w=writer()
 with patch.object(s.logging,'info') as log:
  accepted=await s.authenticate_client_multi(r,w,{'auth_method':'token','auth_token':token,'psk_key':''})
  logs='\n'.join(str(c) for c in log.call_args_list)
  results['credential_logging']={'auth_accepted':accepted,'first_25_credential_characters_logged':token[:25] in logs}
 with patch.object(s.logging,'error'):
  ctx=s.create_ssl_context({'enable_tls':True,'tls_cert_path':'/nonexistent/study-cert','tls_key_path':'/nonexistent/study-key'})
  results['tls_invalid_cert']={'returned_none_instead_of_raising':ctx is None}
 s.CUSTOM_VARIABLES={'Skill Level':'20'}
 r=asyncio.StreamReader();r.feed_data(b'setoption name Skill Level value 1\n');made.clear()
 with patch.object(s.asyncio,'create_subprocess_exec',side_effect=spawn):
  t=asyncio.create_task(s.client_handler(r,writer(),'/mock/engine','','Mock',dict(cfg),None));await asyncio.sleep(.03)
  calls=[c.args[0].decode().strip() for c in made[0].stdin.write.call_args_list]
  results['multiword_option_override']={'configured':'Skill Level=20','client_value_1_forwarded':'setoption name Skill Level value 1' in calls,'override_value_20_forwarded':'setoption name Skill Level value 20' in calls}
  await settle([t])
asyncio.run(main())
print(json.dumps(results,indent=2))
