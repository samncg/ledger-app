import { I } from '../../lib/icons';
import { FREQ_OPTIONS } from '../../lib/constants';
import { relativeDate, ruleEvery } from '../../lib/helpers';
import { t } from '../../lib/i18n';
import { BILL_ALLOC } from '../../lib/bills';

/* Automations — recurring spending such as rent, subscriptions and phone plans */
const FREQ_KEYS={daily:'card.auto.freqDaily',weekly:'card.auto.freqWeekly',monthly:'card.auto.freqMonthly',days:'card.auto.freqDays'};
const freqLabel=k=>FREQ_KEYS[k]?t(FREQ_KEYS[k]):k;
/* A rule's frequency as shown in its row: "Every 30 days" rather than the picker's "Every N days". */
const ruleFreq=r=>r.freq==='days'?t('card.auto.everyDays',{n:ruleEvery(r.every)}):freqLabel(r.freq);
/* How a bill counts: all on its day, or spread over the days it pays for. */
const ALLOC_KEYS={day:'card.auto.allocDay',month:'card.auto.allocMonth',spread:'card.auto.allocSpread'};
const ALLOC_TAGS={month:'card.auto.allocMonthTag',spread:'card.auto.allocSpreadTag'};
export default function AutoCard({
  autoAmount,setAutoAmount,autoCat,setAutoCat,autoFreq,setAutoFreq,autoEvery,setAutoEvery,
  autoStart,setAutoStart,autoNote,setAutoNote,autoAlloc,setAutoAlloc,addAutomation,cats,
  recurring,runRecurring,removeAutomation,toggleAutomation,nextRun,MYR,today,
}){
  return(
    <div className="card fade-in">
      <div className="card-title">
        <span className="card-title-left">
          <span className="card-title-icon"><I.Zap/></span>
          {t('card.auto.title')}
          {recurring.length>0&&<span className="card-title-count">({recurring.length})</span>}
        </span>
        {recurring.length>0&&(
          <button className="link-btn" onClick={()=>runRecurring()} title={t('card.auto.runNowTitle')}>{t('card.auto.runNow')}</button>
        )}
      </div>
      <div className="setup-form">
        <div className="filter-row">
          <input className="input mono" type="number" inputMode="decimal" placeholder={t('card.auto.amountPlaceholder')} value={autoAmount} onChange={e=>setAutoAmount(e.target.value)} onKeyDown={e=>e.key==='Enter'&&addAutomation()}/>
          <select className="input" value={autoCat} onChange={e=>setAutoCat(e.target.value)}>
            {cats.map(c=><option key={c.id} value={c.id}>{c.glyph} {c.label}</option>)}
          </select>
        </div>
        <div className="filter-row">
          <select className="input" value={autoFreq} onChange={e=>setAutoFreq(e.target.value)}>
            {Object.entries(FREQ_OPTIONS).map(([k])=><option key={k} value={k}>{freqLabel(k)}</option>)}
          </select>
          {autoFreq==='days'&&(
            <input className="input mono" type="number" inputMode="numeric" min={1} max={365} step={1}
              placeholder={t('card.auto.daysPlaceholder')} title={t('card.auto.daysPlaceholder')} value={autoEvery}
              onChange={e=>setAutoEvery(e.target.value)} onKeyDown={e=>e.key==='Enter'&&addAutomation()}/>
          )}
          <input className="input mono" type="date" value={autoStart} max={today} onChange={e=>setAutoStart(e.target.value)}/>
        </div>
        <div className="filter-row">
          <select className="input" value={autoAlloc} onChange={e=>setAutoAlloc(e.target.value)}>
            {BILL_ALLOC.map(k=><option key={k} value={k}>{t(ALLOC_KEYS[k])}</option>)}
          </select>
        </div>
        <div className="filter-row">
          <input className="input" type="text" placeholder={t('card.auto.notePlaceholder')} value={autoNote} onChange={e=>setAutoNote(e.target.value)} onKeyDown={e=>e.key==='Enter'&&addAutomation()}/>
          <button className="btn" onClick={addAutomation}><I.Plus/> {t('card.auto.add')}</button>
        </div>
      </div>
      {recurring.length>0?(
        <div className="tx-list" style={{marginTop:12}}>
          {recurring.map(r=>{
            const cat=cats.find(c=>c.id===r.category);
            return(
              <div className="tx-row" key={r.id} style={{opacity:r.active?1:.45}}>
                <span className="tx-glyph">{cat?.glyph||'◌'}</span>
                <div className="tx-main">
                  <div className="tx-cat">{MYR(r.amount)} · {cat?.label||r.category}</div>
                  {r.note&&<div className="tx-note">{r.note}</div>}
                  <div className="auto-rule-note">
                    {ruleFreq(r)} · {t('card.auto.started',{date:relativeDate(r.start,today),next:nextRun(r)})}
                    {ALLOC_TAGS[r.alloc]&&` · ${t(ALLOC_TAGS[r.alloc])}`}
                  </div>
                </div>
                <div className="tx-actions">
                  <button className={`toggle ${r.active?'on':''}`} onClick={()=>toggleAutomation(r)} title={r.active?t('card.auto.pause'):t('card.auto.resume')}/>
                  <button className="tx-action-btn danger" onClick={()=>removeAutomation(r.id)} title={t('card.auto.removeTitle')}><I.Trash/></button>
                </div>
              </div>
            );
          })}
        </div>
      ):(
        <div className="empty" style={{marginTop:12}}>
          <div className="empty-illustration">↻</div>
          {t('card.auto.empty')}
          <div className="empty-sub">{t('card.auto.emptySub')}</div>
        </div>
      )}
    </div>
  );
}
