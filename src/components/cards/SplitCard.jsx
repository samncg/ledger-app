import { useMemo, useState } from 'react';
import { I } from '../../lib/icons';
import { t } from '../../lib/i18n';
import { fmt, uid } from '../../lib/helpers';
import { computeSplit, itemLine } from '../../lib/split';

/** The id that stands for the user in a split; friends are keyed by their name. */
const ME='\u0000me';
const SERVICE_OPTIONS=[0,5,10];
const SST_OPTIONS=[0,6,8];
const FRIENDS_KEY='ledger-split-friends';

/* Recent friends stay on this device (never synced), like the Android app. */
export const loadSplitFriends=()=>{
  try{const v=JSON.parse(localStorage.getItem(FRIENDS_KEY)||'[]');return Array.isArray(v)?v.filter(x=>typeof x==='string'):[]}
  catch{return[]}
};
const rememberSplitFriends=names=>{
  const seen=new Set(),out=[];
  for(const n of [...names,...loadSplitFriends()]){
    const k=n.trim().toLowerCase();if(!k||seen.has(k))continue;
    seen.add(k);out.push(n.trim());if(out.length>=12)break;
  }
  try{localStorage.setItem(FRIENDS_KEY,JSON.stringify(out))}catch{/* storage full: not worth a toast */}
};

const pctLabel=p=>p===0?t('split.none'):`${p}%`;

/**
 * Split a bill with friends, typed in by hand: the people, the items and who had each one,
 * then service charge, SST, discount and 5-sen rounding, all worked out live. "Log my share"
 * records only my part as a spend; the summary can be shared to a chat or copied.
 */
export default function SplitCard({cats,cur,onBack,onLogShare,showToast}){
  const[billName,setBillName]=useState('');
  const[friends,setFriends]=useState([]);
  const[friendDraft,setFriendDraft]=useState('');
  const[payer,setPayer]=useState(ME);
  const[items,setItems]=useState([]);
  const[itemName,setItemName]=useState('');
  const[itemPrice,setItemPrice]=useState('');
  const[itemQty,setItemQty]=useState('');
  const[evenAmount,setEvenAmount]=useState('');
  const[servicePct,setServicePct]=useState(0);
  const[sstPct,setSstPct]=useState(0);
  const[discount,setDiscount]=useState('');
  const[round5,setRound5]=useState(false);
  const[catId,setCatId]=useState(()=>cats.find(c=>c.id==='food')?.id||cats[0]?.id||'other');
  const[recentAll,setRecentAll]=useState(loadSplitFriends);

  const people=[ME,...friends];
  const nameOf=id=>id===ME?t('split.me'):id;
  const M=n=>fmt(n,cur);
  const result=useMemo(
    ()=>computeSplit(people,items,{servicePct,sstPct,discount:parseFloat(discount)||0,roundTo5:round5}),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [friends,items,servicePct,sstPct,discount,round5]);
  const myShare=result.shares[ME]||0;

  const addFriend=raw=>{
    const name=raw.trim();if(!name)return;
    if(name.toLowerCase()===t('split.me').toLowerCase()||friends.some(f=>f.toLowerCase()===name.toLowerCase())){
      showToast(t('split.dupFriend',{name}),'error');return;
    }
    setFriends(f=>[...f,name]);
  };
  const removeFriend=name=>{
    setFriends(f=>f.filter(x=>x!==name));
    if(payer===name)setPayer(ME);
    /* Drop them from items too; an item left with no one goes back to everyone. */
    setItems(list=>list.map(it=>({...it,people:it.people.filter(p=>p!==name)})));
  };
  const addItem=()=>{
    const price=parseFloat(itemPrice);
    if(!(price>0)){showToast(t('toast.invalidAmount'),'error');return}
    const qty=Math.min(99,Math.max(1,parseInt(itemQty,10)||1));
    setItems(list=>[...list,{id:uid(),name:itemName.trim()||`${t('split.itemName')} ${list.length+1}`,price,qty,people:[]}]);
    setItemName('');setItemPrice('');setItemQty('');
  };
  const addEven=()=>{
    const v=parseFloat(evenAmount);
    if(!(v>0)){showToast(t('toast.invalidAmount'),'error');return}
    setItems(list=>[...list,{id:uid(),name:t('split.evenItem'),price:v,qty:1,people:[]}]);
    setEvenAmount('');
  };
  const toggleWho=(id,p)=>setItems(list=>list.map(it=>{
    if(it.id!==id)return it;
    let next=p===null?[]:it.people.includes(p)?it.people.filter(x=>x!==p):[...it.people,p];
    /* Everyone ticked is the same as "everyone": keep it as the empty list. */
    if(next.length>=people.length)next=[];
    return{...it,people:next};
  }));

  const owesLines=()=>people.filter(p=>p!==payer&&(result.shares[p]||0)>0).map(p=>{
    const amount=M(result.shares[p]);
    if(payer===ME)return t('split.owesYou',{name:nameOf(p),amount});
    if(p===ME)return t('split.youOwe',{name:nameOf(payer),amount});
    return t('split.owes',{name:nameOf(p),payer:nameOf(payer),amount});
  });

  const summaryText=()=>{
    const r=result;
    const parts=[`${t('split.subtotal')} ${M(r.subtotal)}`];
    if(r.service>0)parts.push(`${t('split.service')} ${servicePct}% ${M(r.service)}`);
    if(r.sst>0)parts.push(`${t('split.sst')} ${sstPct}% ${M(r.sst)}`);
    if(r.discount>0)parts.push(`${t('split.discount')} −${M(r.discount)}`);
    if(r.rounding!==0)parts.push(`${t('split.roundingAdj')} ${M(r.rounding)}`);
    const owes=owesLines();
    return[
      `${billName.trim()||t('split.title')} — ${M(r.total)}`,
      parts.join(' · '),'',
      ...people.map(p=>`${nameOf(p)}: ${M(r.shares[p]||0)}`),
      ...(owes.length?['',...owes]:[]),
    ].join('\n');
  };

  const share=async()=>{
    rememberSplitFriends(friends);setRecentAll(loadSplitFriends());
    const text=summaryText();
    if(navigator.share){
      try{await navigator.share({text});return}
      catch(e){if(e&&e.name==='AbortError')return}
    }
    try{await navigator.clipboard.writeText(text);showToast(t('split.copied'),'success');return}
    catch{/* blocked (no permission or insecure page): fall back to the old copy below */}
    const ta=document.createElement('textarea');
    ta.value=text;ta.setAttribute('readonly','');ta.style.cssText='position:fixed;opacity:0;top:0;left:0';
    document.body.appendChild(ta);ta.select();
    let ok=false;try{ok=document.execCommand('copy')}catch{ok=false}
    ta.remove();
    showToast(ok?t('split.copied'):t('split.copyFailed'),ok?'success':'error');
  };

  const logShare=()=>{
    if(!(myShare>0)){showToast(t('split.noShare'),'error');return}
    rememberSplitFriends(friends);
    onLogShare(myShare,catId,billName.trim()||t('split.title'));
    onBack();
  };

  const recent=recentAll.filter(r=>!friends.some(f=>f.toLowerCase()===r.toLowerCase()));

  return(
    <div className="card fade-in stagger-1 split-card">
      <div className="card-title">
        <span className="card-title-left">
          <span className="card-title-icon"><I.Wallet/></span>
          {t('split.title')}
        </span>
        <button type="button" className="link-btn" onClick={onBack}>{t('split.backToLog')}</button>
      </div>

      <input className="input" type="text" placeholder={t('split.billPlaceholder')} value={billName}
        onChange={e=>setBillName(e.target.value)} style={{marginBottom:12}}/>

      {/* ── People ── */}
      <div className="field-label">{t('split.people')}</div>
      <div className="cat-pills split-pills">
        <span className="cat-pill active"><span className="cat-dot"/> {t('split.me')}</span>
        {friends.map(f=>(
          <button key={f} type="button" className="cat-pill active" onClick={()=>removeFriend(f)} title={t('log.remove')}>
            {f} <span aria-hidden>×</span>
          </button>
        ))}
      </div>
      <div className="form-row">
        <input className="input" type="text" placeholder={t('split.friendPlaceholder')} value={friendDraft}
          onChange={e=>setFriendDraft(e.target.value)}
          onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();addFriend(friendDraft);setFriendDraft('')}}}/>
        <button type="button" className="btn btn-secondary btn-sm split-btn" onClick={()=>{addFriend(friendDraft);setFriendDraft('')}}>
          <I.Plus/> {t('split.addFriend')}
        </button>
      </div>
      {recent.length>0&&(
        <>
          <div className="split-hint">{t('split.recent')}</div>
          <div className="cat-pills split-pills">
            {recent.map(r=><button key={r} type="button" className="cat-pill" onClick={()=>addFriend(r)}>+ {r}</button>)}
          </div>
        </>
      )}

      {friends.length>0&&(
        <>
          <div className="field-label">{t('split.paidBy')}</div>
          <div className="cat-pills split-pills">
            {people.map(p=>(
              <button key={p} type="button" className={`cat-pill ${payer===p?'active':''}`} onClick={()=>setPayer(p)}>{nameOf(p)}</button>
            ))}
          </div>
        </>
      )}

      {/* ── Items ── */}
      <div className="field-label">{t('split.items')}</div>
      {items.length===0&&<div className="split-hint">{t('split.itemsHint')}</div>}
      {items.map(it=>(
        <div key={it.id} className="split-item">
          <div className="split-item-head">
            <div className="split-item-name">
              <div>{it.name}</div>
              {it.qty>1&&<div className="split-hint">{it.qty} × {M(it.price)}</div>}
            </div>
            <span className="mono split-item-amt">{M(itemLine(it))}</span>
            <button type="button" className="icon-btn split-item-x" onClick={()=>setItems(l=>l.filter(x=>x.id!==it.id))} title={t('log.remove')}><I.Trash/></button>
          </div>
          {people.length>1&&(
            <div className="cat-pills split-pills">
              <button type="button" className={`cat-pill ${it.people.length===0?'active':''}`} onClick={()=>toggleWho(it.id,null)}>{t('split.everyone')}</button>
              {people.map(p=>(
                <button key={p} type="button" className={`cat-pill ${it.people.includes(p)?'active':''}`} onClick={()=>toggleWho(it.id,p)}>{nameOf(p)}</button>
              ))}
            </div>
          )}
        </div>
      ))}
      <input className="input" type="text" placeholder={t('split.itemPlaceholder')} value={itemName}
        onChange={e=>setItemName(e.target.value)} style={{margin:'8px 0'}}
        onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();addItem()}}}/>
      <div className="form-row split-item-row">
        <input className="input mono" type="number" inputMode="decimal" placeholder={t('split.price')} value={itemPrice}
          onChange={e=>setItemPrice(e.target.value)} onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();addItem()}}}/>
        <input className="input mono split-qty" type="number" inputMode="numeric" placeholder={t('split.qty')} value={itemQty}
          onChange={e=>setItemQty(e.target.value.replace(/\D/g,'').slice(0,2))} onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();addItem()}}}/>
        <button type="button" className="btn btn-sm split-btn" onClick={addItem}><I.Plus/> {t('split.addItem')}</button>
      </div>
      {/* The quick way when nobody wants to itemise: one amount shared by everyone. */}
      <div className="split-hint">{t('split.evenTitle')}</div>
      <div className="form-row">
        <input className="input mono" type="number" inputMode="decimal" placeholder={t('split.evenPlaceholder')} value={evenAmount}
          onChange={e=>setEvenAmount(e.target.value)} onKeyDown={e=>{if(e.key==='Enter'){e.preventDefault();addEven()}}}/>
        <button type="button" className="btn btn-secondary btn-sm split-btn" onClick={addEven}>{t('split.evenAdd')}</button>
      </div>

      {/* ── Charges ── */}
      <div className="field-label">{t('split.service')}</div>
      <div className="cat-pills split-pills">
        {SERVICE_OPTIONS.map(o=><button key={o} type="button" className={`cat-pill ${servicePct===o?'active':''}`} onClick={()=>setServicePct(o)}>{pctLabel(o)}</button>)}
      </div>
      <div className="field-label">{t('split.sst')}</div>
      <div className="cat-pills split-pills">
        {SST_OPTIONS.map(o=><button key={o} type="button" className={`cat-pill ${sstPct===o?'active':''}`} onClick={()=>setSstPct(o)}>{pctLabel(o)}</button>)}
      </div>
      <div className="field-label">{t('split.discount')}</div>
      <input className="input mono" type="number" inputMode="decimal" placeholder="0.00" value={discount}
        onChange={e=>setDiscount(e.target.value)}/>
      <div className="toggle-row">
        <div>
          <div className="toggle-label">{t('split.rounding')}</div>
          <div className="toggle-desc">{t('split.roundingDesc')}</div>
        </div>
        <button type="button" className={`toggle ${round5?'on':''}`} onClick={()=>setRound5(v=>!v)} title={t('split.rounding')}/>
      </div>

      {/* ── Summary ── */}
      {result.total>0&&(
        <>
          <div className="split-summary">
            <SumLine label={t('split.subtotal')} value={M(result.subtotal)}/>
            {result.service>0&&<SumLine label={`${t('split.service')} ${servicePct}%`} value={M(result.service)}/>}
            {result.sst>0&&<SumLine label={`${t('split.sst')} ${sstPct}%`} value={M(result.sst)}/>}
            {result.discount>0&&<SumLine label={t('split.discount')} value={'−'+M(result.discount)}/>}
            {result.rounding!==0&&<SumLine label={t('split.roundingAdj')} value={(result.rounding>0?'+':'−')+M(Math.abs(result.rounding))}/>}
            <SumLine label={t('split.total')} value={M(result.total)} bold/>
            <div className="split-divider"/>
            <div className="split-shares-title">{t('split.shares')}</div>
            {people.map(p=><SumLine key={p} label={nameOf(p)} value={M(result.shares[p]||0)}/>)}
            {people.length>1&&<div className="split-owes">{owesLines().map(l=><div key={l}>{l}</div>)}</div>}
          </div>

          <div className="field-label">{t('split.category')}</div>
          <div className="cat-pills">
            {cats.map(c=>(
              <button key={c.id} type="button" className={`cat-pill ${catId===c.id?'active':''}`}
                onClick={()=>setCatId(c.id)} style={{'--cat-color':c.color}}>
                <span className="cat-dot"/> {c.label}
              </button>
            ))}
          </div>
          <button type="button" className="btn btn-block" onClick={logShare} disabled={!(myShare>0)}>
            <I.Plus/> {t('split.logShare',{amount:M(myShare)})}
          </button>
          <button type="button" className="btn btn-ghost btn-block" onClick={share} style={{marginTop:8}}>
            <I.Copy/> {t('split.share')}
          </button>
        </>
      )}
    </div>
  );
}

function SumLine({label,value,bold}){
  return(
    <div className={`split-line ${bold?'bold':''}`}>
      <span>{label}</span><span className="mono">{value}</span>
    </div>
  );
}
