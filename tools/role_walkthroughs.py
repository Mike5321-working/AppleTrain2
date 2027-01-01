"""Build the offline Baiyu host guide. Pass the output directory as the first argument."""

import json
import sys
from html import escape
from pathlib import Path

repo=Path(__file__).resolve().parents[1]
out=Path(sys.argv[1]) if len(sys.argv)>1 else repo/'build/guides'
version=next(line.split('=')[1] for line in (repo/'gradle.properties').read_text(encoding='utf-8').splitlines() if line.startswith('mod_version='))
base=repo/'src/main/resources/data/appletrain/story'
book=json.loads((base/'baiyu.json').read_text(encoding='utf-8'))
scripts=json.loads((base/'episodes.json').read_text(encoding='utf-8'))
catalog=json.loads((base/'cargo.json').read_text(encoding='utf-8'))
goods=catalog['goods']
rules=catalog['rules']


def gear(letter,card_id):
    return goods[letter+str(card_id).zfill(2)]


def invoice(key,chapter):
    if key not in rules:return ''
    r=rules[key]; other=r['peer']; a=r['actor']
    q=r['items']
    funds=r['cash']+r['fee']
    lines=['◇ '+r['title'],chapter['cards'][other-1]['job'] if other else '站务柜台']
    if r.get('proof'):lines.append('须持有'+gear(chapter['code'],r['proof'])['name'])
    if q: lines.append(('交出' if q>0 else '收到')+gear(chapter['code'],a if q>0 else other)['name']+'×'+str(abs(q)))
    if funds: lines.append(('支付' if funds>0 else '入账')+str(abs(funds))+' 枚')
    if r['share']: lines.append('对方另付'+str(r['share'])+' 枚')
    return '<small class="money">'+' · '.join(lines)+'</small>'
# These are four simultaneous perspectives on the same authorised publication.
family = [
    '我把怀表拿在手里，约她到餐车。等她和我互相见证，听见「橱窗那只」，我才确认暗号吻合。她私下认我，只同意报平安。我给编辑的也只有那一句。',
    '我拿着曲谱选见钟表匠，和领队互点见证，再到餐车和钟表匠见证。见面后我再找领队确认交接。我回答「橱窗那只」，核验后选择私下相认。给报馆，我只许登「人已平安」。',
    '我先举起通行章提出陪同。她接受后，我和她互点见证。等她和钟表匠见了面，我再和她互点一次，确认已安全送到。她认不认亲，都不需要向我交代。',
    '我拿出校样，先向双方征询。等两份意见都准许报平安，我才选这条文案，在柜台确认交一份校样，收回预付广告费 3 枚。我看不到他们的暗号和相认结果。'
]


def example(key, steps, cast, chapter, poll):
    """One feasible joint route, shown separately from each participant's perspective."""
    jobs = {p['id']: p['job'] for p in cast}
    notes = {pid: [] for pid in jobs}
    coins = dict.fromkeys(jobs, 12)
    if key == 'A01':
        for pid in jobs: notes[pid].append(family[pid-1])
        coins[4] += 3
        return notes, coins
    # Use the same decisions and money movements for everyone, including the person signing last.
    prefer = {'B02_5b':2, 'C04_13b':2, 'B05_17b':2, 'B05_18b':4}
    answers = {'poll':2, 'witness':1}
    byid = {s['id']:s for s in steps}
    for s in steps:
        pid = s['actor']
        prefix = key+'_'+s['id']
        choices = [(n,o) for n,o in enumerate(s['choices'],1)
                   if all(answers.get(k)==v for k,v in o['when'].items())]
        assert choices, prefix
        idx, option = next(((n,o) for n,o in choices if n == prefer.get(prefix)), choices[0])
        answers[s['id']]=idx
        req = []
        if s.get('poll'):
            req.append('表决选定「'+chapter['events'][poll-1]['go']+'」')
        extra = s.get('witness') or option['when'].get('witness')
        deps = list(dict.fromkeys(jobs[byid[r]['actor']] for r in s['after'] if byid[r]['actor']!=pid))
        if deps: req.append('收到'+'、'.join(deps)+'的答复')
        lead = '等'+'，'.join(req)+'后，' if req else ''
        action = lead+('我再补做一次额外见证，' if extra else '我')+'选「'+option['label']+'」。'
        notes[pid].append(action)
        r=rules.get(prefix+'_'+str(idx))
        if not r: continue
        peer = r['peer']
        assert pid==r['actor']
        for actor in ([pid,peer] if peer else [pid]):
            is_sender=actor==pid
            name = jobs.get(peer,'站务柜台') if is_sender else jobs[pid]
            instruction = ('我把单据送交'+name+'，等对方确认' if peer else '我在柜台单据上点「确认办理」') if is_sender else '我在「待签」核对'+name+'的单据，点「确认收付」'
            count = r['items'] * (1 if is_sender else -1)
            cost = r['cash']+r['fee'] if is_sender else r['share']-r['cash']
            coins[actor]-=cost
            assert coins[actor]>=0
            if count:
                prop = gear(key[0],pid if r['items']>0 else peer)
                instruction += '，'+('交出' if count>0 else '收到')+'「'+prop['name']+'」×'+str(abs(count))
            if cost: instruction+='，'+('付出 ' if cost>0 else '入账 ')+str(abs(cost))+' 枚'
            notes[actor].append(instruction+'。')
    for p in cast:
        pid=p['id']
        contacts={q for s in steps if s['actor']==pid for q in s['meet']}|{s['actor'] for s in steps if pid in s['meet']}
        contacts=sorted(contacts,key=lambda q:(p['target']!=q,q))
        notes[pid].insert(1,'各自交完首步，我依次找'+'、'.join(jobs[q] for q in contacts)+'互点见证。')
    return notes,coins


index=[]
for ch in book['chapters']:
    for n,title in enumerate(ch['scenes'],1):
        key=ch['code']+str(n).zfill(2)
        cast=[p for p in ch['cards'] if p['scene']==n]
        steps=scripts.get(key,[])
        command='/appletrain:story rehearsal '+key
        index.append((key,title,cast,steps,command))

out.mkdir(parents=True,exist_ok=True)
parts = ['''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>白榆线 · 主持人案卷</title><style>
*{box-sizing:border-box}body{margin:0;color:#163a34;background:#f4f0e7;font:16px/1.7 system-ui,sans-serif}header{background:#143d36;color:#fff8e7;border-bottom:4px solid #c89d58}
main,section{max-width:1080px;margin:auto;padding:22px}header b{color:#e8bf7d;letter-spacing:.16em;font-size:13px}h1,h2,h3{font-family:serif;line-height:1.35;margin:.3em 0}h1{font-size:clamp(28px,5vw,42px)}h2{margin-top:30px;font-size:23px}h3{font-size:20px}
p{margin:.5em 0}nav{display:flex;flex-wrap:wrap;gap:10px;align-items:center;margin-bottom:12px}input,select,button{font:inherit;color:inherit;background:#fffdf8;padding:7px 11px;border:1px solid #b5b6a8;border-radius:5px}input{flex:1;min-width:min(260px,100%)}button,summary{cursor:pointer}button:hover,summary:hover{background:#f0e5ce}details{background:#fffdf8;border:1px solid #d1c9b9;border-radius:6px;margin-top:11px;overflow:hidden}
summary{padding:13px 18px}summary b{color:#914a2c;margin-right:12px}summary strong{font-size:18px}summary span{float:right}summary small{display:block;margin-left:20px}
small,output{font-size:14px;color:#53695e}details[open] summary{background:#e5ede6}article{padding:16px}code{user-select:all;display:inline-block;color:#fff;background:#194c45;padding:5px 12px;font-size:14px;border-radius:4px;overflow-wrap:anywhere}aside{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(405px,100%),1fr));gap:20px;margin-top:15px}article div{border-top:2px solid #bd9456;padding-top:4px}
ol{padding-left:22px}li{margin-bottom:10px}em{font-style:normal;color:#8d442b}i{font-size:14px;font-style:normal;color:#8d442b;margin-left:8px}label{display:block;font-size:15px}.money{display:block;border-left:2px solid #b48537;padding:3px 9px;margin:3px 0 7px;background:#f8f2e3;color:#78521c}.gear{font-weight:600;color:#1d6452}footer{margin:36px 0;text-align:center;color:#53695e}
@media(max-width:550px){main,section{padding:15px}summary{padding:12px}summary span{float:none;display:block;margin-left:20px}}
blockquote{margin:14px 0;padding:12px 16px;background:#e7f2ec;border-left:3px solid #377462}blockquote p{margin-bottom:0}strong{font-weight:650}</style><header><section><b>白榆线　／　主持人专用　·　含剧透</b><h1>一百二十位乘客的选择</h1>
120 位乘客　 ·　 36 案　 ·　 AppleTrain @@VERSION@@</section></header><main>
<nav><input type="search" id="q" aria-label="搜索案卷" placeholder="搜案名、职业、人物、卡号或行动…"><select id="ch" aria-label="章节"><option value="">全部章节</option>''']
for ch in book['chapters']:
    parts.append(f'<option value="{ch["code"]}">{ch["code"]} · {ch["title"]}</option>')
parts.append('''</select><select id="size" aria-label="人数"><option value="">全部人数</option><option value="3">三人</option><option value="4">四人</option></select><button id="reset">重置</button></nav>
<output id="count" aria-live="polite">36 案</output>
<p>每案用同一组选择，分别从每个人的角度推演。浅绿色区块写出我的操作与结余。假设人齐、按时签收、不另行转账，涉及表决时采用右项。示例依据剧本与账本推算，其他路线可对照下方条件。</p><p>试演时按人数站进准备区，由管理员输入展开后的指令。人物卡号与案件编号分开计算。正式局用 <code>/appletrain:start</code>，个人心愿必须完成，故交或行车期望再达成一项。</p>
<p>先手持道具右键提交各自首条行动，再按提示在五格内互点见证，双方操作间隔不超过 30 秒。下表列出满员时各人的选择和解锁条件。每步只能选一项，最后一步决定个人结果。</p><p>右键钱袋可看本趟余额和收付，每人初始 12 枚。◇ 账单从此角色的角度显示，付款、收款及交接须在 30 秒内确认。与玩家交易须双方在五格内签收，柜台业务由本人确认。取消、拒收和过期不会扣款。额外见证需另找案外人，试演时和同案人再互点一次即可。</p>''')
a01=['在餐车或一号房门口约见。见面后核对暗号，再按歌手意见决定启事内容，也可直接撤回。','选择见面、托话、找编辑或婉拒。亲自核对暗号后决定是否相认，另行决定允许刊登什么。','提出陪同，获邀后互点见证，陪同到达后再次确认。接受托话则再见钟表匠。若对方拒绝，尊重决定。','向双方征询。只在双方同意的范围内定稿，可以留白，不能公开艺名。']
for key,title,cast,steps,command in index:
    n=int(key[1:])
    chapter=book['chapters'][ord(key[0])-65]
    if n==1:parts.append(f'<h2 data-group="{key[0]}">{key[0]}　{chapter["title"]}　<small>{chapter["trip"]} · {chapter["route"]}</small></h2>')
    jobs={p['id']:p['job'] for p in cast}
    byid={s['id']:s for s in steps}
    poll=n-9 if n>9 else 1 if key=='A02' else 0
    badge=' · 行车事件' if n>=10 else ' · 涉及表决' if poll else ''
    parts.append(f'<details data-group="{key[0]}" data-size="{len(cast)}"><summary><b>{key}</b><strong>{title}</strong><span>{len(cast)} 人{badge}</span><small>{"　".join(jobs.values())}</small></summary><article><code>{command}</code>')
    if poll:
        event=chapter['events'][poll-1]
        parts.append(f'<p><b>{event["title"]}</b>　{event["question"]}　<em>左 · {event["slow"]}　右 · {event["go"]}</em></p>')
    notes,coins=example(key,steps,cast,chapter,poll)
    parts.append('<aside>')
    for p in cast:
        pid=p['id']
        peers={q for s in steps for q in s['meet'] if s['actor']==pid}|{s['actor'] for s in steps if pid in s['meet']}
        my=[s for s in steps if s['actor']==pid]
        prop=gear(key[0],pid)
        parts.append(f'<div><h3>{p["job"]} · {p["name"]}<i>卡 {key[0]}{pid:02}　{p["goal"]} / {p["action"]}</i></h3><span class="gear">随身　{prop["name"]} × {prop["count"]}</span><p>{escape(p["task"])}</p><p>“{escape(p["opening"])}”</p>')
        friend=chapter['cards'][p['friend']-1]
        event_wish=chapter['events'][p['event']-1]
        wish=event_wish['slow' if p['delay'] else 'go']
        parts.append('<blockquote><strong>我会这样走　·　示例结余 '+str(coins[pid])+' 枚</strong><p>'+escape(''.join(notes[pid]))+'</p></blockquote>')
        parts.append(f'<p><small>满员正式局　故交为{friend["job"]} · {friend["name"]}。行车期望为第{p["event"]}次「{wish}」。心愿完成后两项再中一项。</small></p>')
        if key=='A01':
            slip=invoice('print',chapter) if pid==4 else ''
            parts.append(f'<p><em>寻亲行动</em>　{a01[pid-1]}</p>{slip}</div>')
            continue
        parts.append('<b>收尾前须会面</b>　'+'、'.join(jobs[q] for q in sorted(peers))+'<ol>')
        for s in my:
            rec='行车意见可公开' if s.get('report') else '告知'+'、'.join(jobs[q] for q in s['readers']) if s['readers'] else '仅自存'
            deps=['与'+jobs[q]+'见面' for q in s['meet']]+['等'+jobs[byid[r]['actor']]+'第'+str(ord(r[-1])-96)+'步' for r in s['after']]
            if s.get('witness'):deps.append('额外见证')
            if s.get('poll'):deps.append('等表决结果')
            parts.append('<li><b>'+escape(s['prompt'])+'</b><br><small>'+' · '.join([rec]+deps)+'</small>')
            for idx,o in enumerate(s['choices'],1):
                cond=[]
                for k,v in o['when'].items():
                    if k=='poll':cond.append('表决通过「'+event['slow' if v==1 else 'go']+'」')
                    elif k=='witness':cond.append('取得额外见证')
                    else:cond.append(jobs[byid[k]['actor']]+'选「'+byid[k]['choices'][v-1]['label']+'」')
                detail='（需'+'且'.join(cond)+'）' if cond else ''
                parts.append('<label>· '+escape(o['label'])+('〔未署名〕' if o.get('unsigned') else '')+'<em>'+escape(detail)+'</em></label>'+invoice(key+'_'+s['id']+'_'+str(idx),chapter))
            parts.append('</li>')
        parts.append('</ol></div>')
    parts.append('</aside></article></details>')
parts.append('''<footer>白榆线　·　主持人案卷　／　离线版</footer></main><script>
const sel=id=>document.getElementById(id), q=sel("q"), ch=sel("ch"), size=sel("size");
const cases=[...document.querySelectorAll("details")], titles=document.querySelectorAll("h2");
function update(){
 const terms=q.value.trim().toLowerCase().split(/\\s+/);
 const shown=cases.filter(el=>{
   const text=el.textContent.toLowerCase();
   el.hidden=Boolean((ch.value&&el.dataset.group!==ch.value)||(size.value&&el.dataset.size!==size.value)||!terms.every(t=>text.includes(t)));
   return !el.hidden;
 });
 for(const header of titles)header.hidden=!shown.some(el=>el.dataset.group===header.dataset.group);
 if(shown.length===1)shown[0].open=true;
 sel("count").textContent=shown.length?shown.length+" 案　·　展开查看角色与条件":"没有匹配的案件，请换个关键词。";
}
for(const control of [q,ch,size])control.addEventListener("input",update);
sel("reset").onclick=()=>{q.value=ch.value=size.value="";cases.forEach(el=>el.open=false);update();q.focus()};
update();
</script></html>''')
html='\n'.join(parts).replace('@@VERSION@@',version)
assert html.count('<blockquote>')==120
assert html.count('<details ')==36 and html.count('<h3>')==120 and html.count('<label>')==590
assert html.count('class="money"')==70 and html.count('class="gear"')==120
(out/'Baiyu-Cases.html').write_text(html,encoding='utf-8')
