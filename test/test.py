import json,os,sys
from playwright.sync_api import sync_playwright
d=os.path.dirname(os.path.abspath(__file__)); js=open(sys.argv[1] if len(sys.argv)>1 else d+'/../assets/portal.js').read().strip()
good="p'a\"s\\s1"
def flow(b,h,pw):
    g=b.new_page(viewport={'width':360,'height':420},device_scale_factor=3); g.goto('file://'+d+'/mock.html'+h); n=0; seen=[]
    for _ in range(60):
        r=json.loads(g.evaluate(js+'(%s,%s,%d)'%(json.dumps('Student1'),json.dumps(pw),0 if n>=2 else n+1)))
        if 'x' in r: g.mouse.click(r['x']/3,r['y']/3)
        if r['state']=='login': n+=1
        if r['state']=='agree': n-=1
        if not seen or seen[-1]!=r['state']: seen.append(r['state'])
        if r['state'] in('connected','rejected','stopped'): break
        g.wait_for_timeout(700)
    l=g.evaluate('log'); print(h or '#otp',seen,[x[0] for x in l]); return seen,l
with sync_playwright() as p:
    b=p.chromium.launch(); ok=['login','Student1',good,True,False]
    for h in ('#hides','','#id','#nolabel'):
        s,l=flow(b,h,good); assert s[-1]=='connected' and l==[ok,['continue']]
    s,l=flow(b,'#agree',good); assert s[-1]=='connected' and l[-2:]==[ok,['continue']]
    s,l=flow(b,'#twins',good); assert s[-1]=='connected'
    s,l=flow(b,'#realtap',good); assert s[-1]=='connected' and l[-1]==['continue'] and len(l)<=3
    s,l=flow(b,'#id','nope'); assert s[-1]=='rejected' and len(l)==1
print('PASS')
