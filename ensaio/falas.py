import json,sys,time
sys.stdout.reconfigure(encoding='utf-8')
c=sys.argv[1] if len(sys.argv)>1 else ''
for l in open(__import__('os').environ.get('FALAS','/tmp/ens/falas.jsonl'),encoding='utf-8',errors='replace'):
    try: d=json.loads(l)
    except ValueError: continue
    if c and d['chat']!=c: continue
    print(time.strftime('%H:%M:%S',time.localtime(d['t']/1000)),d['de'],d['chat'],'|',d['texto'].replace('\n',' / '))
