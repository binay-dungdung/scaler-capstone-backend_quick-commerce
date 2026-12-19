import matplotlib; matplotlib.use('Agg')
import matplotlib.pyplot as plt
plt.rcParams.update({'font.family':'DejaVu Sans','font.size':10})
import os
OUT=os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','images')+'/'
BLUE='#4A6A8A'; RED='#C0504D'; GREEN='#5B9B5B'; GREY='#999999'

# 5.1 sequence diagram
parts=['Customer\napp','Checkout\nController','DefaultCheckout\nService','store-network\napi','cart\napi','Delivery\nEstimator','Inventory\nService','Postgres']
msgs=[(0,1,'POST /api/v1/checkouts {address, lat, lon}'),(1,2,'startCheckout(command)'),(2,3,'findServingStore(location)'),(2,4,'cart with today\'s prices'),(2,5,'estimate(store): STORE_BUSY?'),
(2,6,'reserveStock(items sorted by product id)'),(6,7,'UPDATE stock SET reserved = reserved + q\nWHERE ... AND on_hand - reserved >= q'),(7,6,'1 row (held) / 0 rows (OUT_OF_STOCK)'),
(2,7,'INSERT checkout + items (same transaction)'),(1,0,'201 {checkoutId, total, expiresAt, ETA}'),(0,1,'POST /api/v1/orders {checkoutId, paymentMethod}'),(2,7,'INSERT order; checkout ORDERED;\nhold until picked; outbox event'),(1,0,'201 order (or same order again: idempotent)')]
fig,ax=plt.subplots(figsize=(11,7.2)); n=len(parts)
for i,p in enumerate(parts):
    ax.text(i,0,p,ha='center',va='center',bbox=dict(boxstyle='round',fc='#F2F5FA',ec=BLUE),fontsize=9)
    ax.plot([i,i],[-0.4,-len(msgs)-0.6],color=GREY,ls='--',lw=0.8)
for k,(a,b,t) in enumerate(msgs):
    y=-(k+1)
    ax.annotate('',xy=(b,y),xytext=(a,y),arrowprops=dict(arrowstyle='->',color='#333333',ls='--' if b<a else '-'))
    ax.text((a+b)/2,y+0.12,t,ha='center',va='bottom',fontsize=7.6)
ax.axhspan(-9.4,-5.6,xmin=0.18,xmax=1,color='#FFF4D6',alpha=0.5,zorder=0); ax.text(7.4,-5.75,'one DB transaction',fontsize=7.5,ha='right',color='#8A6A00')
ax.set_xlim(-0.6,n-0.4); ax.set_ylim(-len(msgs)-0.8,0.6); ax.axis('off'); plt.tight_layout(); plt.savefig(OUT+'f5_1_sequence.png',dpi=200); plt.close()

# 5.3 stock hold benchmark
fig,axs=plt.subplots(1,2,figsize=(10,3.6))
names=['Read, check,\nwrite (no lock)','SELECT ... FOR\nUPDATE, then write','One guarded\nUPDATE (used)']
holds=[1920,1000,1000]; tps=[1762,2226,3945]; lat=[17.8,15.2,8.7]
b=axs[0].bar(names,holds,color=[RED,BLUE,GREEN]); axs[0].axhline(1000,color='#333333',ls='--',lw=1); axs[0].text(2.45,1030,'units in stock: 1,000',ha='right',fontsize=8)
axs[0].set_title('Holds granted for 1,000 units\n(1,920 attempts, 32 clients)',fontsize=10); axs[0].bar_label(b,fontsize=9)
b=axs[1].bar(names,lat,color=[RED,BLUE,GREEN]); axs[1].set_title('Average latency per attempt (ms)\nlower is better',fontsize=10); axs[1].bar_label(b,fmt='%.1f',fontsize=9)
for a in axs: a.spines[['top','right']].set_visible(False); a.tick_params(axis='x',labelsize=8)
plt.tight_layout(); plt.savefig(OUT+'f5_3_stock_hold.png',dpi=200); plt.close()

# 5.4 load test
fig,ax=plt.subplots(figsize=(8,3.4))
rate=[138,805,1040,1192]; p95=[11,20,None,550]
ax.plot([138,805,1192],[11,20,550],marker='o',color=BLUE)
for x,y,t in [(138,11,'load: 138 req/s\np95 4 ms reads, 11 ms writes'),(805,20,'stress 2x: 805 req/s\np95 20 ms'),(1192,550,'1,192 req/s\np95 550 ms')]:
    ax.annotate(t,(x,y),textcoords='offset points',xytext=(-10,18) if x<1000 else (-120,-5),fontsize=8)
ax.axvline(1040,color=RED,ls='--',lw=1); ax.text(1045,300,'knee ~1,040 req/s\nCPU 95%, DB pool queue',fontsize=8,color=RED)
ax.set_xlabel('requests per second (k6, open model)'); ax.set_ylabel('p95 latency (ms)'); ax.set_ylim(0,650); ax.set_xlim(0,1350)
ax.spines[['top','right']].set_visible(False); plt.tight_layout(); plt.savefig(OUT+'f5_4_load.png',dpi=200); plt.close()

# 5.5 layout overload
fig,ax=plt.subplots(figsize=(7,3.2)); import numpy as np
x=np.arange(2); w=0.35
a=ax.bar(x-w/2,[1972,2486],w,label='one app',color=GREY); b=ax.bar(x+w/2,[105,127],w,label='three servers',color=GREEN)
ax.set_xticks(x,['product search','rider location']); ax.set_ylabel('p95 latency (ms)'); ax.legend(frameon=False); ax.bar_label(a,fontsize=8); ax.bar_label(b,fontsize=8)
ax.set_title('p95 under 8x overload, same 4 vCPU machine',fontsize=10); ax.spines[['top','right']].set_visible(False); plt.tight_layout(); plt.savefig(OUT+'f5_5_layouts.png',dpi=200); plt.close()
