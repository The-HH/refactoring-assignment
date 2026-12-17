-- Preserve exact targets from history and the explicit legacy blacklist.
insert into recipient (target, blocked)
select target, bool_or(blocked)
from (
    select tgt as target, bl = 'Y' as blocked from ntf_tx
    union all
    select target, true from blocked_recipient
) legacy
group by target;

-- Old timestamps had no timezone; interpret them in the original app's local zone.
-- Provider message text is omitted because it could contain recipient data.
insert into notification_dispatch
    (id, recipient_id, channel, payload, status, failure_reason, error_detail, created_at, completed_at)
overriding system value
select old.id, recipient.id, old.tp, coalesce(old.pld, ''),
       case old.st when 'S' then 'SENT' when 'R' then 'REJECTED' else 'FAILED' end,
       case old.st when 'S' then null when 'R' then 'CIRCUIT_OPEN'
                   when 'E' then 'CHANNEL_FAILURE' else 'UNKNOWN_FAILURE' end,
       case when old.st = 'R' then 'Channel recovery pending' else null end,
       old.crt at time zone 'Europe/Tallinn',
       greatest(old.crt, old.upd) at time zone 'Europe/Tallinn'
from ntf_tx old
join recipient on recipient.target = old.tgt
order by old.id;

-- The old circuit counter was global. Rebuild a useful per-channel trailing error count.
insert into channel_state (channel, failure_count)
select old.tp, count(*)::integer
from ntf_tx old
where old.st = 'E'
  and old.id > coalesce((select max(success.id) from ntf_tx success
                         where success.tp = old.tp and success.st = 'S'), 0)
group by old.tp;

select setval(pg_get_serial_sequence('notification_dispatch', 'id'),
              greatest(coalesce((select max(id) from notification_dispatch), 0) + 1, 1), false);

do $$
begin
    if (select count(*) from ntf_tx) <> (select count(*) from notification_dispatch) then
        raise exception 'Legacy dispatch transfer count mismatch';
    end if;
end $$;
