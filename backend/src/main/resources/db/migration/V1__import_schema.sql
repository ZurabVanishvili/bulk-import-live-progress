create table import_job (
    id                 uuid          primary key,
    owner              varchar(100)  not null,
    file_name          varchar(255)  not null,
    stored_path        varchar(1000),
    status             varchar(20)   not null,
    total_rows         bigint        not null,
    -- Checkpoint: last data row whose chunk has been committed. Updated in the same
    -- transaction as the chunk's inserts, so a resume never re-inserts a committed row.
    last_committed_row bigint        not null default 0,
    failed_rows        bigint        not null default 0,
    cancel_requested   boolean       not null default false,
    error_message      varchar(1000),
    created_at         timestamptz   not null,
    started_at         timestamptz,
    finished_at        timestamptz,
    updated_at         timestamptz   not null,
    constraint ck_import_job_status check (status in
        ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED', 'INTERRUPTED'))
);

create index ix_import_job_created on import_job (created_at desc);
create index ix_import_job_owner_created on import_job (owner, created_at desc);

create table import_error (
    id         bigserial    primary key,
    job_id     uuid         not null references import_job (id) on delete cascade,
    row_number bigint       not null,
    field      varchar(64)  not null,
    reason     varchar(500) not null
);

create index ix_import_error_job_row on import_error (job_id, row_number);

-- Target table of the import. The primary key (job_id, row_number) makes a duplicate
-- insert of the same source row impossible, even if the checkpoint logic were wrong.
create table customer (
    job_id       uuid          not null references import_job (id) on delete cascade,
    row_number   bigint        not null,
    external_id  varchar(64)   not null,
    email        varchar(254)  not null,
    full_name    varchar(200)  not null,
    country_code char(2)       not null,
    signup_date  date          not null,
    credit_limit numeric(12, 2) not null,
    constraint pk_customer primary key (job_id, row_number)
);
