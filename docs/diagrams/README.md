# Diagrams

The design diagrams of the backend, as PNG images in `images/`, with the scripts that draw them in `source/`.

| Image | What it shows |
| --- | --- |
| `f1_2_system.png` | The parts of the system: clients, the proxy, the servers, Postgres, Redis, Kafka, Elasticsearch and the outside services |
| `f1_1_process.png` | How the project was built, phase by phase |
| `f2_1_usecases.png` | Who uses the system and for what |
| `f3_1_modules.png` | The modules and whose `api` each one uses |
| `f3_2_layers.png` | The layers inside a module and the path of a request |
| `f3_3_ordering.png` | Classes behind checkout, orders and stock |
| `f3_4_payment.png` | Classes behind payments, gateways and refunds |
| `f3_5_delivery.png` | Classes behind riders, deliveries and live updates |
| `f3_6_identity.png` | Classes behind accounts, sessions and tokens |
| `f3_7_orderstates.png` | Order statuses and who may make each move |
| `f4_1_er_identity_stores.png`, `f4_2_er_stock_cart.png`, `f4_3_er_orders.png`, `f4_4_er_platform.png` | The tables of each schema, their keys, and the ids kept across schemas |
| `f5_1_sequence.png` | Start a checkout and place the order, request by request |
| `f5_2_outbox.png` | An event from the outbox table to its consumers |
| `f5_3_stock_hold.png` | Three ways to hold stock, measured (see below) |
| `f5_4_load.png` | p95 latency against request rate in the k6 stress run |
| `f5_5_layouts.png` | Search and rider location latency in one app and in three servers under 8x load |
| `f6_1_ci.png` | The CI pipeline |
| `f6_2_prod.png` | Production on one server |
| `f6_3_aws.png` | The same system on AWS services |

## Draw them again

The scripts need Graphviz and two Python packages:

```shell
sudo apt-get install graphviz        # or: brew install graphviz
pip install graphviz matplotlib
python3 docs/diagrams/source/diagrams.py
python3 docs/diagrams/source/charts.py
```

The schema images read the tables and keys from `source/schema_cols.txt` and `source/schema_cons.txt`. After a
migration changes the tables, write those two files again from a database that has run every migration:

```shell
psql -At -F'|' -c "select c.table_schema, c.table_name, string_agg(c.column_name||':'||c.data_type||case when c.is_nullable='NO' then '!' else '' end, ', ' order by c.ordinal_position) from information_schema.columns c join information_schema.tables t using (table_schema, table_name) where c.table_schema not in ('pg_catalog','information_schema','public') and t.table_type='BASE TABLE' and c.table_name not like 'records_%' group by 1,2 order by 1,2" > docs/diagrams/source/schema_cols.txt
psql -At -F'|' -c "select n.nspname, cl.relname, con.contype, pg_get_constraintdef(con.oid) from pg_constraint con join pg_class cl on cl.oid=con.conrelid join pg_namespace n on n.oid=cl.relnamespace where n.nspname not in ('pg_catalog','information_schema','public') and con.contype in ('p','f','u') and cl.relname not like 'records_2%' order by 1,2,3" > docs/diagrams/source/schema_cons.txt
```

The numbers in the charts come from the load tests (`load-tests/`) and from the stock hold benchmark below; they are
written into `charts.py`, so update them there after a new run.

## Stock hold benchmark

`source/stock-hold-benchmark/` compares three ways to hold one unit of stock when many checkouts want the same
product, and two orders of locking for a two-product hold. Each script is one pgbench transaction on its own small
table in a schema `bench`, so it never touches the app's tables. Run them on a scratch database:

```shell
cd docs/diagrams/source/stock-hold-benchmark
for s in naive forupdate guarded; do
  psql -q -f setup.sql && psql -q -c "insert into bench.stock values (1, 1000, 0)"
  pgbench -n -c 32 -j 4 -t 60 -f $s.sql
  psql -At -c "select count(*) as holds from bench.holds"
done
for s in random2 sorted2; do
  psql -q -f setup.sql && psql -q -c "insert into bench.stock values (1, 100000, 0), (2, 100000, 0)"
  pgbench -n -c 32 -j 4 -T 20 --max-tries=1 --failures-detailed -f $s.sql
done
```

| Script | How it holds a unit |
| --- | --- |
| `naive.sql` | Reads the row, checks in the client, writes the new count: loses updates and sells more than there is |
| `forupdate.sql` | The same after `SELECT ... FOR UPDATE`: correct, two round trips under the lock |
| `guarded.sql` | One `UPDATE ... WHERE on_hand - reserved >= 1`, as `StockRepository.reserve` does |
| `random2.sql`, `sorted2.sql` | Two products held in a random order, or always in id order as `DefaultInventoryService` does |

On a 4 vCPU machine with Postgres 16, 1,920 attempts for 1,000 units gave 1,920 holds with `naive.sql`, and 1,000
with the other two, at about 15 ms and 8.7 ms average latency. The random order had 33 deadlocks in 20 seconds; the
id order had none.
