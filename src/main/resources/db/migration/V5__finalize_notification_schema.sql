-- Drop legacy structures only after the data-copy migration verifies its row count.
drop table blocked_recipient;
drop table dispatch_state;
drop table ntf_tx;
drop sequence ntf_tx_id_seq;
drop function dispatch_clock();

-- The Nth most recent attempt must leave the inclusive window before another send.
create function dispatch_admission(recipient_key bigint, window_seconds bigint, max_attempts integer,
                                   checked_at timestamptz default clock_timestamp())
returns table (started_at timestamptz, retry_after_seconds bigint)
language sql stable
begin atomic
    select checked_at, (
        select floor(extract(epoch from (created_at - checked_at)))::bigint + window_seconds + 1
        from notification_dispatch
        where recipient_id = recipient_key
          and created_at >= checked_at - window_seconds * interval '1 second'
        order by created_at desc
        limit 1 offset (max_attempts - 1)
    );
end;
