/* ═══════════════════════════════════════════
   BILL SPLITTING — pure maths, no UI (same rules as android util/Split.kt).
   Each item is shared equally by the people who had it (an empty list means everyone);
   service charge goes on the subtotal, SST on subtotal + service, then the charges,
   discount and rounding are shared in proportion to what each person ordered.
   ═══════════════════════════════════════════ */

const cents=v=>Math.round(v*100);
const money=c=>c/100;

/** Round a total to the nearest 5 sen (the rounding mechanism for cash bills). */
export const roundTo5Sen=v=>{
  const c=cents(v),r=((c%5)+5)%5;
  return money(r>=3?c+(5-r):c-r);
};

export const itemLine=it=>(Number(it.price)||0)*Math.max(1,it.qty|0||1);

/**
 * Split `items` ({price, qty, people:[]}) between `people` (ids in display order).
 * Shares are whole cents and add up exactly to the total; leftover cents go to the
 * largest fractional remainders.
 */
export function computeSplit(people,items,charges={}){
  const {servicePct=0,sstPct=0,discount=0,roundTo5=false}=charges;
  const everyone=new Set(people);
  const itemShares=Object.fromEntries(people.map(p=>[p,0]));
  for(const it of items){
    const line=itemLine(it);if(line<=0)continue;
    let who=(it.people||[]).filter(p=>everyone.has(p));
    if(!who.length)who=people;
    if(!who.length)continue;
    for(const p of who)itemShares[p]+=line/who.length;
  }
  const clamp=(v,lo,hi)=>Math.min(hi,Math.max(lo,v));
  const subtotal=items.reduce((s,it)=>s+Math.max(0,itemLine(it)),0);
  const service=money(cents(subtotal*clamp(servicePct,0,100)/100));
  const sst=money(cents((subtotal+service)*clamp(sstPct,0,100)/100));
  const before=subtotal+service+sst;
  const disc=clamp(Number(discount)||0,0,before);
  const raw=money(cents(before-disc));
  const total=roundTo5?roundTo5Sen(raw):raw;
  const rounding=money(cents(total-raw));

  const shares={};
  const totalCents=cents(total);
  if(subtotal>0&&people.length){
    const exact=Object.fromEntries(people.map(p=>[p,itemShares[p]/subtotal*totalCents]));
    const floors=Object.fromEntries(people.map(p=>[p,Math.floor(exact[p]+1e-9)]));
    let left=totalCents-people.reduce((s,p)=>s+floors[p],0);
    const order=[...people].sort((a,b)=>(exact[b]-floors[b])-(exact[a]-floors[a]));
    const extra={};
    for(const p of order){
      if(left<=0)break;
      if(itemShares[p]<=0)continue;
      extra[p]=1;left--;
    }
    for(const p of people)shares[p]=money(floors[p]+(extra[p]||0));
  }else people.forEach(p=>{shares[p]=0});
  return{
    subtotal:money(cents(subtotal)),service,sst,discount:money(cents(disc)),rounding,total,shares,
    itemShares:Object.fromEntries(people.map(p=>[p,money(cents(itemShares[p]))])),
  };
}

/** True when the shares add up to the total to the cent. */
export const balanced=r=>cents(Object.values(r.shares).reduce((a,b)=>a+b,0))===cents(r.total);
