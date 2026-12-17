create table recipient (
    id bigint generated always as identity primary key,
    target text not null unique,
    blocked boolean not null default false
);
create table channel_state (
    channel varchar(32) primary key,
    failure_count integer not null default 0 check (failure_count >= 0),
    recovery_at timestamptz
);
create table recipient_channel_state (
    id bigint generated always as identity primary key,
    recipient_id bigint not null references recipient(id),
    channel varchar(32) not null,
    consecutive_failures integer not null default 0 check (consecutive_failures >= 0),
    suppressed boolean not null default false,
    unique (recipient_id, channel)
);
create table notification_dispatch (
    id bigint generated always as identity primary key,
    recipient_id bigint not null references recipient(id),
    channel varchar(32) not null,
    payload text not null,
    status varchar(16) not null,
    failure_reason varchar(32),
    error_detail varchar(255),
    created_at timestamptz not null,
    completed_at timestamptz not null default clock_timestamp(),
    constraint valid_dispatch_outcome check (
        (status = 'SENT' and failure_reason is null and error_detail is null)
        or (status = 'FAILED' and failure_reason in ('TARGET_FAILURE', 'CHANNEL_FAILURE', 'UNKNOWN_FAILURE'))
        or (status = 'REJECTED' and failure_reason = 'CIRCUIT_OPEN')
    )
);
create index dispatch_rate on notification_dispatch (recipient_id, created_at);
