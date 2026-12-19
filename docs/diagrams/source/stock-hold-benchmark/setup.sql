drop schema if exists bench cascade; create schema bench;
create table bench.stock(id int primary key, on_hand int not null, reserved int not null);
create table bench.holds(id bigserial primary key, stock_id int);
