create table blocked_recipient (
    target varchar(255) primary key,
    check (target <> '' and target = lower(trim(target)))
);
