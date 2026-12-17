-- Reach the schema and state used at "Merge pull request #1 from The-HH/lab".
create index if not exists ix_ntf_tx_tgt_crt on ntf_tx (tgt, crt);
drop index if exists ix_ntf_tx_tgt;
create table if not exists dispatch_state (
    id integer primary key check (id = 1), failure_count integer not null, dispatch_count integer not null
);
insert into dispatch_state (id, failure_count, dispatch_count)
select 1, coalesce((select fc from ntf_tx order by id desc limit 1), 0), coalesce(max(dc), 0)
from ntf_tx where true on conflict (id) do nothing;
create sequence if not exists ntf_tx_id_seq;
select setval('ntf_tx_id_seq', coalesce(max(id), 0) + 1, false) from ntf_tx;
create table if not exists blocked_recipient (
    target varchar(255) primary key,
    check (target <> '' and target = lower(trim(target)))
);
-- PostgreSQL equivalent of the old H2 alias; preserve local wall-clock semantics.
create or replace function dispatch_clock() returns timestamp
language sql volatile as $$ select localtimestamp(3) $$;
