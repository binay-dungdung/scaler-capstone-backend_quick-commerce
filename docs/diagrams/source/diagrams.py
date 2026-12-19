import graphviz, os, html
E=lambda xs:[html.escape(x) for x in xs]
HERE=os.path.dirname(os.path.abspath(__file__))
OUT=os.path.join(HERE,'..','images')
FONT='Helvetica'
def g(name, engine='dot', **attrs):
    d=graphviz.Digraph(name, engine=engine, format='png')
    d.attr(dpi='200', fontname=FONT, **attrs)
    d.attr('node', fontname=FONT, fontsize='11', shape='box', style='rounded,filled', fillcolor='#F2F5FA', color='#4A6A8A')
    d.attr('edge', fontname=FONT, fontsize='9', color='#555555')
    return d
def save(d): d.render(os.path.join(OUT,d.name), cleanup=True)

# 1.1 development process
d=g('f1_1_process', rankdir='LR', nodesep='0.5', ranksep='0.4')
steps=[('Requirements and\nearly design\n(Aug - Oct)','#FFF4D6'),('Core modules\nidentity, stores, catalog,\ninventory, cart, orders\n(Milestones 1-32)','#F2F5FA'),('Payments, delivery,\nETA, emails, OTP login\n(Milestones 33-47)','#F2F5FA'),('Restructure, Kafka,\nsearch, audit, observability\n(Milestones 49-54)','#F2F5FA'),('Load tests, split layout,\nPostman, CI, live updates,\ndemo, deployment\n(Milestones 55-61)','#F2F5FA'),('Docs, test guide,\nscenario testing,\nreport (Milestones 62-68)','#E3F1E3')]
for i,(s,c) in enumerate(steps): d.node(f's{i}',s,fillcolor=c)
for i in range(len(steps)-1): d.edge(f's{i}',f's{i+1}', constraint='false' if i==2 else 'true')
with d.subgraph() as r: r.attr(rank='same'); r.node('s0'); r.node('s3')
with d.subgraph() as r: r.attr(rank='same'); r.node('s1'); r.node('s4')
with d.subgraph() as r: r.attr(rank='same'); r.node('s2'); r.node('s5')
d.edge('s0','s3',style='invis')
d.node('loop','Each milestone: design note -> code -> tests -> mvn verify -> review -> commit', shape='note', fillcolor='#FFFFFF')

save(d)

# 1.2 system overview
d=g('f1_2_system', rankdir='TB', nodesep='0.4', ranksep='0.5')
with d.subgraph(name='cluster_c') as c:
    c.attr(label='Clients', style='dashed', color='#999999')
    for n in ['Customer app','Store staff app','Rider app','Admin tools','Live delivery demo\n(React)']: c.node(n, fillcolor='#FFFFFF')
d.node('edge','nginx (local) / Caddy (production)\nHTTPS, routing by path', fillcolor='#FFF4D6')
for n in ['Customer app','Store staff app','Rider app','Admin tools','Live delivery demo\n(React)']: d.edge(n,'edge')
with d.subgraph(name='cluster_s') as c:
    c.attr(label='Spring Boot servers (same code base)', style='dashed', color='#999999')
    c.node('main','quick-commerce-server\nall modules by default', fillcolor='#DDE8F5')
    c.node('search','search-server\n(split layout only)')
    c.node('track','tracking-server\n(split layout only)')
for n in ['main','search','track']: d.edge('edge',n)
with d.subgraph(name='cluster_d') as c:
    c.attr(label='Data and messaging', style='dashed', color='#999999')
    c.node('pg','PostgreSQL 16\none schema per module', shape='cylinder', fillcolor='#E3F1E3')
    c.node('redis','Redis 7\nsession status, rate limits', shape='cylinder', fillcolor='#E3F1E3')
    c.node('kafka','Kafka 3.9\nevents (from outbox)', shape='cylinder', fillcolor='#E3F1E3')
    c.node('es','Elasticsearch 8.18\nproduct index', shape='cylinder', fillcolor='#E3F1E3')
for s in ['main','search','track']:
    for t in ['pg','redis','kafka','es']:
        if s=='track' and t=='es': continue
        if s=='search' and t=='redis': pass
        d.edge(s,t, color='#999999', arrowsize='0.6')
d.node('ext','Razorpay / Stripe\nSMTP, Twilio', fillcolor='#FBE3E3')
d.edge('main','ext',style='dashed')
save(d)

# 2.1 use cases
d=g('f2_1_usecases', engine='dot', rankdir='LR', nodesep='0.12', ranksep='1.1')
d.attr('node', shape='ellipse', style='filled', fillcolor='#F2F5FA', fontsize='10')
actors={'Customer':['Sign up / log in (email or SMS code)','Find serving store and delivery time','Browse and search products','Manage cart','Check out and place order','Pay online or cash on delivery','Track order live','Cancel order / get refund','Delete account'],
'Store operator':['See store orders live','Pick and pack orders','Receive and write off stock'],
'Rider':['Start and end shift','Send location','Pick up and deliver order'],
'Catalog admin':['Manage categories and products'],
'Platform admin':['Manage stores and operators','Grant and revoke roles','Read audit log','Replay dead letters','Rebuild search index','Retry failed refunds'],
'Payment gateway':['Send signed webhook']}
for a,ucs in actors.items():
    d.node(a, a, shape='plaintext', style='', fontsize='12', image='', fontname=FONT+' Bold')
    for u in ucs:
        d.node(u,u)
        d.edge(a,u,arrowhead='none')
d.edge('Pay online or cash on delivery','Send signed webhook',style='dashed',label='«include»',arrowhead='open',dir='back')
save(d)

# 3.1 module dependencies
d=g('f3_1_modules', rankdir='BT', nodesep='0.25', ranksep='0.45')
deps={'messaging':['shared'],'notification':['shared'],'identity':['notification'],'store-network':['identity'],'catalog':[],
'inventory':['catalog','identity','store-network'],'cart':['catalog','identity','inventory','store-network'],'payment':['identity'],
'ordering':['cart','catalog','identity','inventory','messaging','payment','store-network'],'delivery':['identity','messaging','ordering','store-network'],
'live-updates':['delivery','identity','messaging','ordering','store-network'],'search':['catalog','inventory','messaging','store-network'],'audit':['messaging']}
d.node('shared',fillcolor='#FFF4D6')
for m,ds in deps.items():
    d.node(m, fillcolor='#DDE8F5' if m in ('ordering','inventory','payment','delivery') else '#F2F5FA')
    for x in ds: d.edge(m,x)
save(d)

# 3.2 layers
d=g('f3_2_layers', rankdir='LR', nodesep='0.3')
for n,l in [('client','HTTP client'),('sec','Security filter\nJWT + session check'),('ctl','controllers\n(validate dto, map result)'),('svc','services\nDefaultXService\n@Transactional'),('repo','repositories\nSpring Data JPA'),('db','Postgres schema')]:
    d.node(n,l, shape='cylinder' if n=='db' else 'box')
d.edges([('client','sec'),('sec','ctl'),('ctl','svc'),('svc','repo'),('repo','db')])
d.node('models','models\nentities with rules', fillcolor='#FFF4D6'); d.edge('svc','models',style='dashed'); d.edge('repo','models',style='dashed')
d.node('api','api package\nservice interfaces, records,\nevents, listener interfaces', fillcolor='#E3F1E3'); d.edge('svc','api',style='dashed',label='implements')
d.node('other','Other module', fillcolor='#FFFFFF'); d.edge('other','api',label='calls only')
d.node('dto','dtos\nrequest / response records'); d.edge('ctl','dto',style='dashed')
save(d)

def cls(d, name, fields, methods, color='#F2F5FA'):
    f='<BR ALIGN="LEFT"/>'.join(E(fields))+'<BR ALIGN="LEFT"/>'
    m='<BR ALIGN="LEFT"/>'.join(E(methods))+'<BR ALIGN="LEFT"/>'
    d.node(name, label=f'<<TABLE BORDER="0" CELLBORDER="1" CELLSPACING="0" CELLPADDING="4" BGCOLOR="{color}"><TR><TD><B>{name}</B></TD></TR><TR><TD ALIGN="LEFT">{f}</TD></TR><TR><TD ALIGN="LEFT">{m}</TD></TR></TABLE>>', shape='plaintext', style='')
def iface(d,name,methods):
    m='<BR ALIGN="LEFT"/>'.join(E(methods))+'<BR ALIGN="LEFT"/>'
    d.node(name, label=f'<<TABLE BORDER="0" CELLBORDER="1" CELLSPACING="0" CELLPADDING="4" BGCOLOR="#E3F1E3"><TR><TD><I>«interface»</I><BR/><B>{name}</B></TD></TR><TR><TD ALIGN="LEFT">{m}</TD></TR></TABLE>>', shape='plaintext', style='')

# 3.3 ordering + inventory
d=g('f3_3_ordering', rankdir='TB', nodesep='0.4', ranksep='0.5')
cls(d,'Checkout',['- id: UUID','- accountId, storeId: UUID','- reservationId: UUID','- status: CheckoutStatus','- address: Address','- expiresAt, endedAt: Instant'],['+ open(...): Checkout','+ total(): Money','+ hasRunOut(now): boolean','+ markOrdered(now)','+ markReplaced(now)'])
cls(d,'Order',['- id: UUID','- accountId, storeId: UUID','- checkoutId, reservationId: UUID','- status: OrderStatus','- paymentMethod: PaymentMethod','- placedAt, promisedBy: Instant'],['+ place(checkout, method, now): Order','+ total(): Money','+ canMoveTo(next): boolean','+ moveTo(next, now, source, by)','+ promiseBy(instant)'])
cls(d,'PricedItem',['- productId: UUID','- productName, packSize','- quantity: int','- price: Money'],['+ subtotal(): Money'])
cls(d,'StatusChange',['- status: OrderStatus','- changedAt: Instant','- source: StatusChangeSource','- changedBy: UUID'],[' '])
cls(d,'Reservation',['- id, storeId: UUID','- status: ReservationStatus','- expiresAt, endedAt: Instant'],['+ hold(store, items, now, for)','+ isActive(): boolean','+ hasRunOut(now): boolean'],'#FFF4D6')
cls(d,'Stock',['- storeId, productId: UUID','- onHand, reserved: int','- version: long'],['+ available(): int'],'#FFF4D6')
iface(d,'CheckoutService',['+ startCheckout(cmd): Result<CheckoutDetails, CheckoutFailure>','+ placeOrder(cmd): Result<PlacedOrder, PlaceOrderFailure>'])
iface(d,'InventoryService',['+ reserveStock(cmd): Result<..., ReserveStockFailure>','+ holdUntilPicked(id)','+ markPicked(id)','+ releaseReservation(id)'])
iface(d,'OrderStatusListener',['+ orderStatusChanged(OrderDetails)'])
iface(d,'DeliveryEstimator',['+ estimate(store, location): DeliveryEstimate'])
d.edge('Checkout','PricedItem',label='1..*',arrowtail='diamond',dir='back')
d.edge('Order','PricedItem',label='1..*',arrowtail='diamond',dir='back')
d.edge('Order','StatusChange',label='history 1..*',arrowtail='diamond',dir='back')
d.edge('Order','Checkout',label='placed from 1',style='dashed')
d.edge('Checkout','Reservation',label='holds (by id)',style='dashed')
d.edge('Reservation','Stock',label='reserves units of',style='dashed')
d.edge('CheckoutService','Checkout',style='dashed',label='creates')
d.edge('CheckoutService','InventoryService',label='calls')
d.edge('CheckoutService','DeliveryEstimator',label='asks')
d.edge('Order','OrderStatusListener',label='each move notifies',style='dashed')
save(d)

# 3.4 payment
d=g('f3_4_payment', rankdir='TB', nodesep='0.4')
cls(d,'Payment',['- id, orderId, accountId: UUID','- amount: Money','- status: PaymentStatus','- gateway: GatewayName','- gatewayOrderId, gatewayPaymentId','- failedAttempts: int','- expiresAt, paidAt: Instant'],['+ start(order, account, amount, now, expiresAt)','+ attachGatewayOrder(...)','+ markPaid(gatewayPaymentId, now)','+ recordPaidAfterEnd(...)','+ recordFailedAttempt(reason, now)','+ markExpired(now) / markCancelled(now)'])
cls(d,'Refund',['- id, paymentId, orderId: UUID','- amount: Money','- status: RefundStatus','- round, attempts: int','- nextAttemptAt: Instant'],['+ request(payment, reason, now)','+ claim(now, leaseEndsAt)','+ markProcessing / markRefunded','+ markFailed / retryLater','+ sendAgain(now)'])
iface(d,'PaymentGateway',['+ name(): GatewayName','+ createOrder(payment)','+ findOrder(payment)','+ refund(refund)','+ closeOrder(payment)'])
for n in ['RazorpayPaymentGateway','StripePaymentGateway','SimulatedPaymentGateway']: d.node(n,n)
d.node('GuardedPaymentGateway','GuardedPaymentGateway\n(circuit breaker: 5 failures,\nopen 30 s, one trial call)',fillcolor='#FFF4D6')
d.node('PaymentGateways','PaymentGateways\nregistry + fallback order')
iface(d,'PaymentListener',['+ paymentSucceeded(orderId)','+ paymentEnded(orderId)'])
d.node('OrderPaymentListener','OrderPaymentListener\n(ordering module)',fillcolor='#DDE8F5')
for n in ['RazorpayPaymentGateway','StripePaymentGateway','SimulatedPaymentGateway']: d.edge(n,'PaymentGateway',arrowhead='onormal',style='dashed')
d.edge('GuardedPaymentGateway','PaymentGateway',label='wraps',arrowhead='odiamond')
d.edge('PaymentGateways','GuardedPaymentGateway',label='1..*')
d.edge('Payment','Refund',label='0..1',arrowhead='none')
d.edge('OrderPaymentListener','PaymentListener',arrowhead='onormal',style='dashed')
save(d)

# 3.5 delivery & identity
d=g('f3_5_delivery', rankdir='TB', nodesep='0.4')
cls(d,'Rider',['- accountId (PK), storeId: UUID','- status: OFF_DUTY | AVAILABLE | ON_DELIVERY','- statusChangedAt: Instant','- lastLatitude, lastLongitude','- locatedAt: Instant'],['(changed by guarded updates)'])
cls(d,'Delivery',['- orderId (PK), storeId, customerId','- status: DeliveryStatus','- riderId: UUID','- packedAt, assignedAt,','  pickedUpAt, deliveredAt','- version: long'],['+ assignTo(rider, now)','+ unassign()','+ pickUp(now)','+ deliver(now)'])
d.node('RiderAssigner','RiderAssigner\noldest waiting delivery ->\nlongest-waiting rider\n(SKIP LOCKED, every 15 s)',fillcolor='#FFF4D6')
d.node('DeliveryOrderListener','DeliveryOrderListener\nimplements OrderStatusListener\n(starts delivery on PACKED)',fillcolor='#DDE8F5')
d.node('DefaultDeliveryEstimator','DefaultDeliveryEstimator\nimplements DeliveryEstimator',fillcolor='#DDE8F5')
d.node('LiveStreams','LiveStreams (live-updates)\nSSE emitters per order / rider / store\nfed from Kafka')
d.edge('Delivery','Rider',label='0..1 rider',arrowhead='none')
d.edge('RiderAssigner','Delivery',label='assigns'); d.edge('RiderAssigner','Rider')
d.edge('DeliveryOrderListener','Delivery',label='creates'); d.edge('LiveStreams','Delivery',label='reads events',style='dashed')
save(d)

d=g('f3_6_identity', rankdir='TB', nodesep='0.4')
cls(d,'Account',['- id: UUID','- email, passwordHash (optional)','- mobileNumber (optional)','- displayName','- status: ACTIVE | LOCKED | DELETED','- roles: Set<Role>'],['+ register(email, hash, name, now)','+ signUpWithMobileNumber(...)','+ grantRole / revokeRole','+ changePassword(hash)','+ lock() / unlock() / delete(now)'])
cls(d,'Session',['- id: UUID (sid claim)','- accountId: UUID','- userAgent, ipAddress','- lastUsedAt, revokedAt'],['+ start(account, client, now)','+ isActive(): boolean'])
cls(d,'RefreshToken',['- id, sessionId, accountId','- tokenHash','- expiresAt','- revoked, replacedByTokenId'],['used once; reuse ends','the whole session'])
cls(d,'OtpCode',['- purpose: LOGIN | ADD_MOBILE_NUMBER','- mobileNumber, codeHash','- expiresAt, wrongTries'],[' '])
d.node('SessionCheck','SessionCheck\nRedis cache -> sessions table',fillcolor='#FFF4D6')
d.node('AccessTokenIssuer','JWT issuer\nRS256, 15 min, kid rotation',fillcolor='#FFF4D6')
d.edge('Account','Session',label='1 to 0..10',arrowhead='none'); d.edge('Session','RefreshToken',label='1 to *',arrowhead='none'); d.edge('Account','OtpCode',label='0..*',arrowhead='none')
d.edge('SessionCheck','Session',style='dashed'); d.edge('AccessTokenIssuer','Session',style='dashed',label='sid')
save(d)

# 3.7 order states
d=g('f3_7_orderstates', rankdir='TB', nodesep='0.6')
d.attr('node', shape='box', style='rounded,filled')
for s in ['PAYMENT_PENDING','CONFIRMED','PICKING','PACKED','OUT_FOR_DELIVERY','DELIVERED','CANCELLED']: d.node(s, fillcolor='#E3F1E3' if s=='DELIVERED' else ('#FBE3E3' if s=='CANCELLED' else '#F2F5FA'))
d.node('start','',shape='point',width='0.15')
d.edge('start','PAYMENT_PENDING',label='online'); d.edge('start','CONFIRMED',label='cash on delivery')
d.edge('PAYMENT_PENDING','CONFIRMED',label='gateway paid (webhook)')
d.edge('CONFIRMED','PICKING',label='store'); d.edge('PICKING','PACKED',label='store')
d.edge('PACKED','OUT_FOR_DELIVERY',label='rider picks up'); d.edge('OUT_FOR_DELIVERY','DELIVERED',label='rider hands over')
d.edge('PAYMENT_PENDING','CANCELLED',label='payment expired / customer',style='dashed'); d.edge('CONFIRMED','CANCELLED',label='customer / store (refund if paid)',style='dashed')
save(d)

# 4.1 ER diagram
import collections
cols=collections.OrderedDict()
for line in open(os.path.join(HERE,'schema_cols.txt')):
    sch,t,c=line.strip().split('|',2); cols[(sch,t)]=[x.split(':')[0] for x in c.split(', ')]
pks={}; fks=[]
for line in open(os.path.join(HERE,'schema_cons.txt')):
    sch,t,k,dfn=line.strip().split('|',3)
    if k=='p': pks[(sch,t)]=dfn
    if k=='f':
        import re
        m=re.search(r'REFERENCES (\w+)\.(\w+)',dfn); fks.append(((sch,t),(m.group(1),m.group(2))))
def er(name, schemas, logical):
    d=g(name, engine='dot', rankdir='TB', nodesep='0.3', ranksep='0.5')
    for sch in schemas:
        with d.subgraph(name='cluster_'+sch) as c:
            c.attr(label='schema '+sch, style='dashed', color='#999999', fontsize='12')
            for (s_,t),cl in cols.items():
                if s_!=sch: continue
                pk=pks.get((s_,t),'')
                rows=''.join(f'<TR><TD ALIGN="LEFT">{"<B>" if x in pk else ""}{html.escape(x)}{"</B>" if x in pk else ""}</TD></TR>' for x in cl[:10])
                if len(cl)>10: rows+=f'<TR><TD ALIGN="LEFT"><I>+ {len(cl)-10} more</I></TD></TR>'
                c.node(f'{s_}.{t}', label=f'<<TABLE BORDER="0" CELLBORDER="1" CELLSPACING="0" CELLPADDING="2" BGCOLOR="{colors[sch]}"><TR><TD><B>{t}</B></TD></TR>{rows}</TABLE>>', shape='plaintext', style='', fontsize='9')
    for x,y in fks:
        if x[0] in schemas: d.edge(f'{x[0]}.{x[1]}',f'{y[0]}.{y[1]}', arrowhead='tee', arrowtail='crow', dir='both', color='#333333')
    for x,y in logical:
        d.node(y, shape='box', style='dashed', fillcolor='#FFFFFF') if y.split('.')[0] not in schemas else None
        d.edge(x,y, style='dotted', color='#888888', arrowhead='open', label='id only')
    save(d)
colors={'identity':'#DDE8F5','storenetwork':'#E3F1E3','catalog':'#FFF4D6','inventory':'#FFF4D6','cart':'#F2F5FA','ordering':'#FBE3E3','payment':'#EDE3F5','delivery':'#E3F1E3','messaging':'#F2F2F2','notification':'#F2F2F2','audit':'#F2F2F2'}
er('f4_1_er_identity_stores', ['identity','storenetwork','catalog'], [('storenetwork.store_operators','identity.accounts')])
er('f4_2_er_stock_cart', ['inventory','cart'], [('inventory.stock','catalog.products'),('inventory.stock','storenetwork.dark_stores'),('cart.carts','identity.accounts')])
er('f4_3_er_orders', ['ordering','payment','delivery'], [('ordering.checkouts','inventory.reservations'),('ordering.orders','identity.accounts'),('ordering.orders','storenetwork.dark_stores'),('payment.payments','ordering.orders'),('delivery.deliveries','ordering.orders'),('delivery.riders','identity.accounts')])
er('f4_4_er_platform', ['messaging','notification','audit'], [])
# 5.2 outbox flow
d=g('f5_2_outbox', rankdir='LR', nodesep='0.35')
d.node('svc','Service method\n@Transactional')
d.node('tx','One DB transaction:\nbusiness rows +\nmessaging.outbox_events row', shape='box', fillcolor='#FFF4D6')
d.node('relay','OutboxRelay\n(lease holder only,\nin position order)')
d.node('kafka','Kafka topic\nkey = order / product id', shape='cylinder', fillcolor='#E3F1E3')
d.node('c1','order-emails\n(processed_events dedupe)'); d.node('c2','search-index\n(version guard)'); d.node('c3','live-updates\n(SSE streams)'); d.node('c4','audit-log\n(ON CONFLICT DO NOTHING)')
d.node('dlt','retry topics -> dead-letter\nmessaging.dead_letters\n(admin replay)', fillcolor='#FBE3E3')
d.edges([('svc','tx'),('tx','relay'),('relay','kafka')])
for c in ['c1','c2','c3','c4']: d.edge('kafka',c)
d.edge('c1','dlt',style='dashed',label='keeps failing')
save(d)

# 6.1 CI pipeline
d=g('f6_1_ci', rankdir='LR', nodesep='0.3')
for n,l in [('push','git push /\npull request'),('build','build\nmvn clean verify\n~1,500 tests + JaCoCo'),('sys','system tests\nDocker images,\nPostman walkthroughs\n(one app and split)'),('dep','deploy test\nproduction compose,\nbackup and restore'),('demo','demo app\nVitest + image'),('img','images\namd64 + arm64,\nSBOM, provenance'),('ghcr','GitHub Container\nRegistry'),('srv','Server: deploy.sh\nrolling restart')]:
    d.node(n,l, fillcolor='#E3F1E3' if n in ('ghcr','srv') else '#F2F5FA')
d.edges([('push','build'),('build','sys'),('build','dep'),('push','demo'),('sys','img'),('img','ghcr'),('ghcr','srv')])
d.edge('ghcr','srv',style='invis')
save(d)

# 6.2 production
d=g('f6_2_prod', rankdir='TB', nodesep='0.35')
d.node('net','Internet  (80, 443)',shape='plaintext',style='')
with d.subgraph(name='cluster_h') as c:
    c.attr(label='One Linux server (Ubuntu 24.04, 4 vCPU, 16 GB), Docker Compose; firewall: 22 from admin IP, 80, 443', style='dashed', color='#999999')
    c.node('caddy','Caddy\nTLS (Let\'s Encrypt), api.<domain>, grafana.<domain>',fillcolor='#FFF4D6')
    c.node('app','quick-commerce-server\n(+ search-server, tracking-server)',fillcolor='#DDE8F5')
    c.node('pg','Postgres 16 + WAL-G',shape='cylinder',fillcolor='#E3F1E3'); c.node('r','Redis',shape='cylinder',fillcolor='#E3F1E3'); c.node('k','Kafka',shape='cylinder',fillcolor='#E3F1E3'); c.node('es','Elasticsearch',shape='cylinder',fillcolor='#E3F1E3')
    c.node('mon','Prometheus, Alertmanager,\nGrafana, node-exporter')
d.node('s3','Object storage (S3-compatible)\nencrypted base backups + WAL\nkeep 14 days, weekly restore drill',fillcolor='#FBE3E3')
d.edge('net','caddy'); d.edge('caddy','app'); d.edge('caddy','mon',label='grafana')
for t in ['pg','r','k','es']: d.edge('app',t)
d.edge('pg','s3',label='WAL every 60 s,\nnightly base backup'); d.edge('mon','app',style='dashed',label='scrape')
save(d)

# 6.3 AWS mapping
d=g('f6_3_aws', rankdir='TB', nodesep='0.3')
with d.subgraph(name='cluster_vpc') as v:
    v.attr(label='VPC (2 availability zones)', style='dashed', color='#999999')
    with v.subgraph(name='cluster_pub') as p:
        p.attr(label='Public subnets', style='dashed', color='#BBBBBB'); p.node('alb','Application Load Balancer\nHTTPS (ACM certificate)\nSG: 443 from internet',fillcolor='#FFF4D6')
    with v.subgraph(name='cluster_app') as p:
        p.attr(label='Private app subnets', style='dashed', color='#BBBBBB'); p.node('ec2','EC2 Auto Scaling group / ECS\nquick-commerce-server (+ search, tracking)\nSG: 8080 from ALB SG only',fillcolor='#DDE8F5')
    with v.subgraph(name='cluster_data') as p:
        p.attr(label='Private data subnets', style='dashed', color='#BBBBBB')
        for n,l in [('rds','RDS PostgreSQL Multi-AZ\nSG: 5432 from app SG'),('ec','ElastiCache Redis\nSG: 6379 from app SG'),('msk','Amazon MSK (Kafka)'),('os','OpenSearch Service')]: p.node(n,l,shape='cylinder',fillcolor='#E3F1E3')
d.node('users','Clients',shape='plaintext',style='')
d.node('sm','Secrets Manager\n(JWT key, DB password,\nwebhook secrets)'); d.node('cw','CloudWatch / Managed\nPrometheus + Grafana'); d.node('ecr','ECR or GHCR\nimages from CI')
d.edge('users','alb'); d.edge('alb','ec2')
for t in ['rds','ec','msk','os']: d.edge('ec2',t)
d.edge('ec2','sm',style='dashed'); d.edge('ec2','cw',style='dashed'); d.edge('ecr','ec2',style='dashed',label='pull')
save(d)
