-- Read the database JVM clock even inside a transaction that waited for a lock.
create alias dispatch_clock for 'java.time.LocalDateTime.now()';
