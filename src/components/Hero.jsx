import { useEffect,useRef,useState } from 'react';
import { I } from '../lib/icons';
import { t } from '../lib/i18n';

/* Hero — daily allowance, balance, and the budget progress strip */
export default function Hero({
  heroLabel,heroValue,MYR,healthBadge,balancesOn,topUpTotal,
  setMoveMode,setShowTopUp,todayRemaining,dailyBudget,effectiveMonthlyBudget,settings,reservedToday=0,todaySpent=0,
  runningBalance,avgDailySpend,daysOver,projectedTotal,projectedDelta,
  budgetPctFull,periodSpent,dayCells,theme,today,relativeDate,elapsedDays,bankedSoFar,
  progressFrozen=false,
  bankedByMonth=[],savedMonthsExcluded=[],onToggleSavedMonth=()=>{},lang='en',
}){
  const[showMonths,setShowMonths]=useState(false);
  const countedMonths=bankedByMonth.filter(m=>!savedMonthsExcluded.includes(m.month)).length;
  const monthName=m=>{
    const[y,mo]=m.split('-').map(Number);
    try{return new Date(y,mo-1,1).toLocaleDateString(lang||undefined,{month:'short',year:'numeric'})}
    catch(e){return m}
  };
  /* The budget bar keeps its old width while a sheet covers the dashboard, so the climb to the
     new figure is spent in front of the user once that sheet closes. It also flashes as it
     grows, which is the web's stand-in for the Android haptics. */
  const prevPct=useRef(budgetPctFull);
  const[shownPct,setShownPct]=useState(budgetPctFull);
  const[fillPulse,setFillPulse]=useState(false);
  useEffect(()=>{
    if(progressFrozen)return;
    if(budgetPctFull>prevPct.current+0.01)setFillPulse(true);
    prevPct.current=budgetPctFull;
    setShownPct(budgetPctFull);
  },[budgetPctFull,progressFrozen]);
  useEffect(()=>{
    if(!fillPulse)return;
    const id=setTimeout(()=>setFillPulse(false),900);
    return()=>clearTimeout(id);
  },[fillPulse]);
  return(
    <div className="hero fade-in">
      <div className="hero-accent"/>
      <div className="hero-glow"/>
      <div className="hero-top">
        <div>
          <div className="hero-label">{heroLabel}</div>
          <div className={`hero-number mono ${heroValue<0?'negative':''}`}>{MYR(heroValue)}</div>
          <div className="hero-meta">
            {healthBadge()}
            {/* What today's spending has come to so far — red once it runs past the allowance. */}
            <span className={`hero-badge ${todayRemaining<0?'neg':'dim'}`}><I.Trend style={{width:11,height:11}}/> {t('hero.spentToday',{amount:MYR(todaySpent)})}</span>
            {topUpTotal>0&&(
              <span className="hero-badge pos"><I.Zap style={{width:11,height:11}}/> {MYR(topUpTotal)} {balancesOn?t('history.movedToBudget'):t('history.toppedUp')}</span>
            )}
          </div>
        </div>
        <button className="btn btn-secondary btn-sm" onClick={()=>{setMoveMode("budget");setShowTopUp(true)}} title={balancesOn?t('hero.moveMoney'):t('hero.topUp')}>
          {balancesOn?<I.Wallet style={{width:14,height:14}}/>:<I.Zap style={{width:14,height:14}}/>} {balancesOn?t('hero.moveMoney'):t('hero.topUp')}
        </button>
      </div>
      {todayRemaining<0&&(()=>{
        /* The sentence wraps the amount in a <strong>, so split the translation on
           the placeholder and slot the formatted figure between the halves. */
        const parts=t('hero.overTodayBy',{amount:'\u0000'}).split('\u0000');
        return(
          <div className="overspend">
            {parts[0]}<strong className="mono">{MYR(Math.abs(todayRemaining))}</strong>{parts[1]}
          </div>
        );
      })()}
      <div className="hero-stats">
        <div>
          <div className="hero-stat-label">{t('hero.dailyAllowance')}</div>
          <div className="hero-stat-value">{MYR(dailyBudget)}</div>
          {/* With bills spread over today, say where the rest of the allowance went. */}
          <div className="hero-stat-note">{reservedToday>0.005?t('hero.billsSetAside',{amount:MYR(reservedToday)}):`${MYR(effectiveMonthlyBudget)} / ${settings.periodDays}d`}</div>
        </div>
        {balancesOn?(
          <button type="button" className={`hero-stat-btn${showMonths?' open':''}`} onClick={()=>setShowMonths(v=>!v)} aria-expanded={showMonths} title={t('hero.savedMonthsTitle')}>
            <div className="hero-stat-label">{t('hero.savedToBalance')} <I.ChevronDown className="hero-stat-chev" style={{width:10,height:10}}/></div>
            <div className="hero-stat-value" style={{color:bankedSoFar<0?'var(--negative)':'var(--positive)'}}>{MYR(bankedSoFar)}</div>
            <div className="hero-stat-note">{countedMonths<bankedByMonth.length?t('hero.savedMonthsNote',{n:countedMonths,total:bankedByMonth.length}):t('hero.leftoverBanked')}</div>
          </button>
        ):(
          <div>
            <div className="hero-stat-label">{runningBalance<0?t('hero.totalOver'):t('hero.rollover')}</div>
            <div className="hero-stat-value" style={{color:runningBalance<0?'var(--negative)':'var(--positive)'}}>{MYR(Math.abs(runningBalance))}</div>
            <div className="hero-stat-note">{runningBalance<0?t('hero.spentOverAllowance'):t('hero.unspentCarries')}</div>
          </div>
        )}
        <div>
          <div className="hero-stat-label">{t('hero.avgPerDay')}</div>
          <div className="hero-stat-value">{MYR(avgDailySpend)}</div>
          <div className="hero-stat-note">
            {avgDailySpend<=dailyBudget?t('hero.underAllowance'):t('hero.overAllowance')}
            {daysOver>0&&` · ${daysOver}d`}
          </div>
        </div>
        <div>
          <div className="hero-stat-label">{t('hero.projectedTotal')}</div>
          <div className="hero-stat-value" style={{color:projectedDelta<0?'var(--negative)':'var(--text)'}}>{MYR(projectedTotal)}</div>
          <div className="hero-stat-note">
            {projectedDelta<0?t('hero.overIfPace',{amount:MYR(Math.abs(projectedDelta))}):t('hero.leftIfPace',{amount:MYR(projectedDelta)})}
          </div>
        </div>
      </div>

      {balancesOn&&showMonths&&(
        <div className="saved-months fade-in">
          <div className="saved-months-head">
            <span className="strip-label">{t('hero.savedMonthsTitle')}</span>
            <span className="saved-months-hint">{t('hero.savedMonthsHint')}</span>
          </div>
          <div className="saved-months-list">
            {bankedByMonth.map(m=>{
              const on=!savedMonthsExcluded.includes(m.month);
              return(
                <button key={m.month} type="button" className={`saved-month${on?' on':''}`} aria-pressed={on} onClick={()=>onToggleSavedMonth(m.month)}>
                  <span>{monthName(m.month)}</span>
                  <span className="mono" style={{color:on?(m.amount<0?'var(--negative)':'var(--positive)'):undefined}}>{MYR(m.amount)}</span>
                </button>
              );
            })}
          </div>
        </div>
      )}

      <div style={{marginBottom:22}}>
        <div style={{display:'flex',justifyContent:'space-between',alignItems:'baseline',marginBottom:6}}>
          <span className="strip-label">{t('hero.budgetProgress')}</span>
          {/* The real share used, uncapped, so going over reads as e.g. "112% used" in red. */}
          {(()=>{const used=effectiveMonthlyBudget>0?periodSpent/effectiveMonthlyBudget*100:0;return(
            <span className="mono" style={{fontSize:11,color:used>100?'var(--negative)':'var(--text-dim)'}}>
              {MYR(periodSpent)} / {MYR(effectiveMonthlyBudget)} · {t('hero.pctUsed',{pct:Math.round(used)})}
            </span>
          )})()}
        </div>
        <div className="piggy-progress">
          <div className={`piggy-progress-fill hero-progress-fill${fillPulse?' pulse':''}`} style={{width:`${shownPct}%`,background:periodSpent>effectiveMonthlyBudget?'var(--negative)':'var(--accent)'}}/>
        </div>
      </div>

      <div className="strip-wrap">
        <div className="strip-header">
          <span className="strip-label">{t('hero.dailySpendPeriod')}</span>
          <span className="strip-progress">{t('hero.dayOf',{day:elapsedDays,total:settings.periodDays})}</span>
        </div>
        <div className="strip">
          {dayCells.map(c=>{
            const pct=c.isFuture?8:Math.max(8,Math.min(100,(c.spent/((dailyBudget||1)*1.6))*100));
            let color=theme.borderStrong;
            /* Warn as soon as 3 or less is left for the day; red only once well over. */
            if(!c.isFuture)color=c.delta>3?theme.positive:c.delta>=-dailyBudget*0.4?theme.warning:theme.negative;
            return(
              <div key={c.date} className={`tick ${c.isToday?"today":""}`}
                title={`${relativeDate(c.date,today)} · Spent ${MYR(c.spent)} · ${c.delta>=0?'Left':'Over'} ${MYR(Math.abs(c.delta))}`}
                style={{height:`${pct}%`,background:color,opacity:c.isFuture?.35:1}}
              />
            );
          })}
        </div>
        <div className="strip-legend">
          <span><span className="legend-dot" style={{background:theme.positive}}/>{t('hero.under')}</span>
          <span><span className="legend-dot" style={{background:theme.warning}}/>{t('hero.near')}</span>
          <span><span className="legend-dot" style={{background:theme.negative}}/>{t('hero.over2')}</span>
          <span><span className="legend-dot" style={{background:theme.accent}}/>{t('hero.today')}</span>
        </div>
      </div>
    </div>
  );
}
