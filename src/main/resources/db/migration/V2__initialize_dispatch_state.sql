create index ix_ntf_tx_tgt_crt on ntf_tx (tgt, crt);
drop index if exists ix_ntf_tx_tgt;

create table dispatch_state (
    id integer primary key check (id = 1),
    failure_count integer not null,
    dispatch_count integer not null
);

insert into dispatch_state (id, failure_count, dispatch_count)
values (
    1,
    coalesce((select fc from ntf_tx order by id desc limit 1), 0),
    (select coalesce(max(dc), 0) from ntf_tx)
);

create sequence ntf_tx_id_seq start with (select coalesce(max(id), 0) + 1 from ntf_tx);
