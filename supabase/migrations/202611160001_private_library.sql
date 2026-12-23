-- Reservations count toward quota until explicitly cleaned up; expiry never frees space by itself.
create table public.libraries (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null unique references auth.users(id) on delete cascade,
  title text not null default 'My music',
  created_at timestamptz not null default now()
);
create table public.tracks (
  id uuid primary key,
  owner_id uuid not null references auth.users(id) on delete cascade,
  library_id uuid not null references public.libraries(id) on delete cascade,
  object_path text not null unique,
  title text not null check (length(title) between 1 and 200),
  artist text not null check (length(artist) between 1 and 200),
  duration_ms bigint not null check (duration_ms > 0),
  size_bytes bigint not null check (size_bytes between 1 and 20971520),
  status text not null default 'pending' check (status in ('pending','ready')),
  reserved_at timestamptz not null default now(),
  created_at timestamptz not null default now()
);
create index tracks_owner_status on public.tracks(owner_id, status);
alter table public.libraries enable row level security;
alter table public.tracks enable row level security;
revoke all on public.libraries, public.tracks from anon, authenticated;
grant select on public.libraries, public.tracks to authenticated;
create policy library_owner_read on public.libraries for select to authenticated
  using (owner_id = (select auth.uid()));
create policy track_owner_read on public.tracks for select to authenticated
  using (owner_id = (select auth.uid()));

create function public.reserve_upload(
  p_id uuid, p_title text, p_artist text, p_duration_ms bigint, p_size_bytes bigint
) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  caller uuid := auth.uid();
  lib uuid;
  existing public.tracks;
  result public.tracks;
begin
  if caller is null then raise exception 'Authentication required'; end if;
  if p_id is null or p_title is null or length(trim(p_title)) not between 1 and 200
     or p_artist is null or length(trim(p_artist)) not between 1 and 200
     or p_duration_ms is null or p_duration_ms <= 0
     or p_size_bytes is null or p_size_bytes not between 1 and 20971520
  then raise exception 'Invalid upload'; end if;
  perform pg_catalog.pg_advisory_xact_lock(790162001);
  select * into existing from public.tracks where id = p_id;
  if found then
    if existing.owner_id <> caller or existing.size_bytes <> p_size_bytes
       or existing.title <> trim(p_title) or existing.artist <> trim(p_artist)
       or existing.duration_ms <> p_duration_ms then raise exception 'Upload conflict'; end if;
    return to_jsonb(existing);
  end if;
  if (select coalesce(sum(size_bytes),0) from public.tracks where owner_id = caller) + p_size_bytes > 104857600
    then raise exception 'Personal storage allowance reached'; end if;
  if (select coalesce(sum(size_bytes),0) from public.tracks) + p_size_bytes > 838860800
    then raise exception 'Project storage allowance reached'; end if;
  insert into public.libraries(owner_id) values(caller) on conflict(owner_id) do nothing;
  select id into lib from public.libraries where owner_id = caller;
  insert into public.tracks(id, owner_id, library_id, object_path, title, artist, duration_ms, size_bytes)
  values(p_id, caller, lib, caller::text || '/' || p_id::text || '.mp3', trim(p_title), trim(p_artist), p_duration_ms, p_size_bytes)
  returning * into result;
  return to_jsonb(result);
end $$;

create function public.finalize_upload(p_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare item public.tracks; stored_size bigint; stored_type text;
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  select * into item from public.tracks where id = p_id and owner_id = auth.uid() for update;
  if not found then raise exception 'Upload not found'; end if;
  if item.status = 'ready' then return; end if;
  select (metadata->>'size')::bigint, metadata->>'mimetype' into stored_size, stored_type
    from storage.objects where bucket_id = 'music' and name = item.object_path;
  if stored_size is distinct from item.size_bytes or stored_type is distinct from 'audio/mpeg'
    then raise exception 'Uploaded object does not match reservation'; end if;
  update public.tracks set status = 'ready', created_at = now() where id = p_id;
end $$;
revoke all on function public.reserve_upload(uuid,text,text,bigint,bigint) from public, anon;
revoke all on function public.finalize_upload(uuid) from public, anon;
grant execute on function public.reserve_upload(uuid,text,text,bigint,bigint) to authenticated;
grant execute on function public.finalize_upload(uuid) to authenticated;

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values ('music','music',false,20971520,array['audio/mpeg']);
create policy music_reserved_insert on storage.objects for insert to authenticated
with check (bucket_id = 'music' and exists (
  select 1 from public.tracks t where t.object_path = name
    and t.owner_id = (select auth.uid()) and t.status = 'pending'
    and t.reserved_at > now() - interval '24 hours'
));
create policy music_owner_read on storage.objects for select to authenticated
using (bucket_id = 'music' and exists (
  select 1 from public.tracks t where t.object_path = name
    and t.owner_id = (select auth.uid()) and t.status = 'ready'
));
-- No object update/delete policies: clients cannot overwrite finalized audio or bypass reservations.
