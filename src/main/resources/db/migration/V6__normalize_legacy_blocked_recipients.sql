-- The runtime checks the shared Locale.ROOT lowercase recipient row.
-- Recreate that marker for legacy blocked rows while retaining exact history targets.
insert into recipient (target, blocked)
select lower(target), true
from recipient
where blocked
group by lower(target)
on conflict (target) do update set blocked = true;
