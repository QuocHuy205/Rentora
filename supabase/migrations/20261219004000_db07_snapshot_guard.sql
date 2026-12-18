begin;
create or replace function private.guard_invoice_snapshot() returns trigger language plpgsql set search_path='' as $$
begin
  -- PostgreSQL recomputes the generated range after BEFORE triggers.
  if tg_op='DELETE' or old.status='void'
    or (to_jsonb(old)-array['period','status','version','issued_at','voided_at','void_reason']) is distinct from
       (to_jsonb(new)-array['period','status','version','issued_at','voided_at','void_reason'])
    or (old.status='issued' and (new.issued_at is distinct from old.issued_at or new.status not in ('issued','void')))
    or (new.status='draft' and new.issued_at is not null)
    or (old.status='draft' and new.status='void' and new.issued_at is not null)
    or new.version<>old.version+1 then raise exception using errcode='23514',message='INVOICE_IMMUTABLE'; end if;
  return new;
end $$;
create function private.require_invoice_draft_for_line() returns trigger language plpgsql set search_path='' as $$
begin
  if not exists(select 1 from private.invoices where id=new.invoice_id and status='draft') then
    raise exception using errcode='23514',message='INVOICE_IMMUTABLE';
  end if;
  return new;
end $$;
create trigger invoice_item_insert_only_draft before insert on private.invoice_items
  for each row execute function private.require_invoice_draft_for_line();
create trigger invoice_source_insert_only_draft before insert on private.invoice_reading_sources
  for each row execute function private.require_invoice_draft_for_line();
revoke all on function private.require_invoice_draft_for_line() from public,anon,authenticated;
commit;
