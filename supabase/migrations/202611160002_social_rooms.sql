-- All room mutations serialize on rooms; clients only receive committed snapshots.
alter table public.tracks drop constraint tracks_status_check;
alter table public.tracks add constraint tracks_status_check check(status in ('pending','ready','deleting'));
create table public.library_members (
 library_id uuid references public.libraries on delete cascade, user_id uuid references auth.users on delete cascade,
 joined_at timestamptz not null default now(), primary key(library_id,user_id)
);
create table public.rooms (
 id uuid primary key default gen_random_uuid(), creator_id uuid not null references auth.users on delete cascade,
 title text not null check(length(trim(title)) between 1 and 100), closed boolean not null default false, created_at timestamptz not null default now()
);
create table public.room_members (
 room_id uuid references public.rooms on delete cascade, user_id uuid references auth.users on delete cascade,
 joined_at timestamptz not null default now(), primary key(room_id,user_id)
);
create table public.room_track_grants (
 room_id uuid references public.rooms on delete cascade, track_id uuid references public.tracks on delete cascade,
 owner_id uuid not null references auth.users on delete cascade, primary key(room_id,track_id)
);
create table public.queue_entries (
 id uuid primary key default gen_random_uuid(), room_id uuid not null references public.rooms on delete cascade,
 track_id uuid not null references public.tracks on delete cascade, position bigint not null,
 added_by uuid not null references auth.users on delete cascade, unique(room_id,position) deferrable initially deferred
);
create index queue_room_track on public.queue_entries(room_id,track_id);
create table public.room_playback (
 room_id uuid primary key references public.rooms on delete cascade, entry_id uuid references public.queue_entries on delete set null,
 playing boolean not null default false, position_ms bigint not null default 0 check(position_ms>=0),
 anchor_time timestamptz not null default now(), revision bigint not null default 0 check(revision>=0)
);
create table public.invitations (
 scope text not null check(scope in ('library','room')), scope_id uuid not null, token_hash bytea not null unique,
 expires_at timestamptz not null, creator_id uuid not null references auth.users on delete cascade, primary key(scope,scope_id)
);
create table public.room_commands (
 room_id uuid references public.rooms on delete cascade, request_id uuid not null, user_id uuid not null references auth.users on delete cascade,
 result jsonb not null, primary key(room_id,request_id)
);

-- Definer helpers deliberately bypass table RLS to avoid recursive policy evaluation.
create function public.is_room_member(p_room_id uuid) returns boolean language sql stable security definer set search_path='' as $$
 select auth.uid() is not null and exists(select 1 from public.room_members m join public.rooms r on r.id=m.room_id where m.room_id=p_room_id and m.user_id=auth.uid() and not r.closed)
$$;
create function public.can_read_room(p_room_id uuid) returns boolean language sql stable security definer set search_path='' as $$
 select auth.uid() is not null and exists(select 1 from public.room_members where room_id=p_room_id and user_id=auth.uid())
$$;
create function public.can_read_library(p_library_id uuid) returns boolean language sql stable security definer set search_path='' as $$
 select auth.uid() is not null and (exists(select 1 from public.libraries where id=p_library_id and owner_id=auth.uid()) or exists(select 1 from public.library_members where library_id=p_library_id and user_id=auth.uid()))
$$;
create function public.can_read_track(p_track_id uuid) returns boolean language sql stable security definer set search_path='' as $$
 select auth.uid() is not null and exists(select 1 from public.tracks t where t.id=p_track_id and
 (t.owner_id=auth.uid() or (t.status='ready' and (public.can_read_library(t.library_id) or exists(select 1 from public.room_track_grants g where g.track_id=t.id and public.is_room_member(g.room_id))))))
$$;
-- Hold the reservation row until Storage INSERT commits so deletion cannot reclaim a pending upload in flight.
create function public.can_insert_music(p_name text) returns boolean language plpgsql security definer set search_path='' as $$
begin
 if auth.uid() is null then return false; end if;
 perform 1 from public.tracks where object_path=p_name and owner_id=auth.uid() and status='pending' and reserved_at>now()-interval '24 hours' for share;
 return found;
end $$;
drop policy music_reserved_insert on storage.objects;
create policy music_reserved_insert on storage.objects for insert to authenticated with check(bucket_id='music' and public.can_insert_music(name));
drop policy library_owner_read on public.libraries;
drop policy track_owner_read on public.tracks;
create policy library_authorized_read on public.libraries for select to authenticated using(public.can_read_library(id));
create policy track_authorized_read on public.tracks for select to authenticated using(public.can_read_track(id));
drop policy music_owner_read on storage.objects;
-- Storage removal requires SELECT too; only the owner retains cleanup access after deletion begins.
create policy music_authorized_read on storage.objects for select to authenticated using(bucket_id='music' and exists(select 1 from public.tracks t where t.object_path=name and ((t.status='ready' and public.can_read_track(t.id)) or (t.status='deleting' and t.owner_id=auth.uid()))));
create policy music_deleting_remove on storage.objects for delete to authenticated using(bucket_id='music' and exists(select 1 from public.tracks t where t.object_path=name and t.owner_id=auth.uid() and t.status='deleting'));

create function public.get_room_snapshot(p_room_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare result jsonb;
begin
 if not public.can_read_room(p_room_id) then raise exception 'Room unavailable'; end if;
 select jsonb_build_object('room_id',r.id,'title',r.title,'creator_id',r.creator_id,'closed',r.closed,'revision',p.revision,'server_time',clock_timestamp(),
 'playback',jsonb_build_object('entry_id',p.entry_id,'playing',p.playing,'position_ms',p.position_ms,'anchor_time',p.anchor_time),
 'queue',coalesce((select jsonb_agg(jsonb_build_object('entry_id',q.id,'track_id',t.id,'position',q.position,'title',t.title,'artist',t.artist,'duration_ms',t.duration_ms,'object_path',t.object_path,'owner_id',t.owner_id,'library_id',t.library_id) order by q.position) from public.queue_entries q join public.tracks t on t.id=q.track_id where q.room_id=r.id and t.status='ready'),'[]'::jsonb),
 'members',coalesce((select jsonb_agg(jsonb_build_object('user_id',m.user_id,'display_name',coalesce(nullif(left(u.raw_user_meta_data->>'name',80),''),'Listener')) order by m.joined_at) from public.room_members m join auth.users u on u.id=m.user_id where m.room_id=r.id),'[]'::jsonb))
 into result from public.rooms r join public.room_playback p on p.room_id=r.id where r.id=p_room_id;
 return result;
end $$;
create function public.apply_room_command(p_room_id uuid,p_request_id uuid,p_expected_revision bigint,p_action text,p_payload jsonb default '{}'::jsonb) returns jsonb language plpgsql security definer set search_path='' as $$
declare p public.room_playback; result jsonb; prior public.room_commands; item public.queue_entries; target uuid; duration bigint; pos bigint; current_order bigint; ids uuid[]; n integer;
begin
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 perform 1 from public.rooms where id=p_room_id for update;
 if not public.is_room_member(p_room_id) then raise exception 'Room unavailable'; end if;
 if p_request_id is null then raise exception 'Request ID required'; end if;
 select * into prior from public.room_commands where room_id=p_room_id and request_id=p_request_id;
 if found then
  if prior.user_id<>auth.uid() then raise exception 'Request ID conflict'; end if;
  return public.get_room_snapshot(p_room_id)||jsonb_build_object('deduplicated',true);
 end if;
 select * into p from public.room_playback where room_id=p_room_id;
 if p_expected_revision is distinct from p.revision then return public.get_room_snapshot(p_room_id)||jsonb_build_object('conflict',true); end if;
 select q.position,t.duration_ms into current_order,duration from public.queue_entries q join public.tracks t on t.id=q.track_id where q.id=p.entry_id;
 pos:=least(coalesce(duration,0),p.position_ms+case when p.playing then greatest(0,(extract(epoch from(clock_timestamp()-p.anchor_time))*1000)::bigint) else 0 end);
 if p_action='append' then
  target:=(p_payload->>'track_id')::uuid;
  perform public.share_track_to_room(p_room_id,target);
  insert into public.queue_entries(room_id,track_id,position,added_by) values(p_room_id,target,(select coalesce(max(position),0)+1 from public.queue_entries where room_id=p_room_id),auth.uid()) returning id into target;
  if p.entry_id is null then update public.room_playback set entry_id=target,position_ms=0,anchor_time=clock_timestamp(),playing=false where room_id=p_room_id; end if;
 elsif p_action='remove' then
  target:=(p_payload->>'entry_id')::uuid;
  if not exists(select 1 from public.queue_entries where room_id=p_room_id and id=target) then raise exception 'Entry unavailable'; end if;
  perform public.remove_room_entries(p_room_id,null,target);
 elsif p_action='reorder' then
  if jsonb_typeof(p_payload->'entry_ids') is distinct from 'array' then raise exception 'Future entries required'; end if;
  select coalesce(array_agg(value::uuid),'{}'::uuid[]) into ids from jsonb_array_elements_text(p_payload->'entry_ids');
  if cardinality(ids)<>(select count(*) from public.queue_entries where room_id=p_room_id and position>coalesce(current_order,0)) or cardinality(ids)<>(select count(distinct x) from unnest(ids) x) or exists(select 1 from unnest(ids) x where not exists(select 1 from public.queue_entries q where q.id=x and q.room_id=p_room_id and q.position>coalesce(current_order,0))) then raise exception 'Reorder requires each future entry exactly once'; end if;
  for n in 1..cardinality(ids) loop update public.queue_entries set position=coalesce(current_order,0)+n where id=ids[n]; end loop;
 elsif p_action in ('play','pause','seek','next','previous','advance') then
  if p.entry_id is null then raise exception 'Queue empty'; end if;
  target:=p.entry_id;
  if p_action='seek' then
   if p_payload->>'position_ms' is null then raise exception 'Position required'; end if;
   pos:=(p_payload->>'position_ms')::bigint;
   if pos<0 or pos>duration then raise exception 'Invalid position'; end if;
  elsif p_action in ('next','advance') then
   if p_action='advance' and ((p_payload->>'entry_id')::uuid is distinct from p.entry_id or not p.playing or pos<duration) then raise exception 'Track has not ended'; end if;
   select id into target from public.queue_entries where room_id=p_room_id and position>current_order order by position limit 1;
   if target is null then target:=p.entry_id; pos:=duration; p.playing:=false; else pos:=0; end if;
  elsif p_action='previous' then
   if pos>3000 then pos:=0; else
    select id into target from public.queue_entries where room_id=p_room_id and position<current_order order by position desc limit 1;
    target:=coalesce(target,p.entry_id); pos:=0;
   end if;
  elsif p_action='play' then p.playing:=true;
  elsif p_action='pause' then p.playing:=false;
  end if;
  update public.room_playback set entry_id=target,playing=p.playing,position_ms=pos,anchor_time=clock_timestamp() where room_id=p_room_id;
 else raise exception 'Unknown room command'; end if;
 if p_action<>'remove' then update public.room_playback set revision=revision+1 where room_id=p_room_id; end if;
 result:=public.get_room_snapshot(p_room_id)||jsonb_build_object('conflict',false);
 insert into public.room_commands values(p_room_id,p_request_id,auth.uid(),result);
 return result;
end $$;

create function public.leave_room(p_room_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
begin
 perform 1 from public.rooms where id=p_room_id for update;
 if not public.can_read_room(p_room_id) then raise exception 'Room unavailable'; end if;
 delete from public.room_members where room_id=p_room_id and user_id=auth.uid();
 update public.room_playback set revision=revision+1 where room_id=p_room_id;
 return jsonb_build_object('left',true);
end $$;
create function public.close_room(p_room_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
begin
 perform 1 from public.rooms where id=p_room_id and creator_id=auth.uid() for update;
 if not found then raise exception 'Room unavailable'; end if;
 update public.rooms set closed=true where id=p_room_id;
 update public.room_playback set entry_id=null,playing=false,position_ms=0,revision=revision+1,anchor_time=clock_timestamp() where room_id=p_room_id;
 delete from public.queue_entries where room_id=p_room_id;
 delete from public.room_track_grants where room_id=p_room_id;
 delete from public.invitations where scope='room' and scope_id=p_room_id;
 return jsonb_build_object('closed',true);
end $$;

create function public.begin_track_deletion(p_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare item public.tracks; room_id uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 select * into item from public.tracks where id=p_id and owner_id=auth.uid();
 if not found then return jsonb_build_object('deleted',true); end if;
 -- Lock all rooms before the track so append/unshare/deletion share one lock order.
 for room_id in select id from public.rooms order by id for update loop
  if exists(select 1 from public.queue_entries where queue_entries.room_id=begin_track_deletion.room_id and track_id=p_id) then perform public.remove_room_entries(room_id,p_id,null); end if;
 end loop;
 select * into item from public.tracks where id=p_id and owner_id=auth.uid() for update;
 if not found then return jsonb_build_object('deleted',true); end if;
 update public.tracks set status='deleting' where id=p_id returning * into item;
 delete from public.room_track_grants where track_id=p_id;
 return to_jsonb(item);
end $$;
create function public.finalize_track_deletion(p_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare item public.tracks;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 select * into item from public.tracks where id=p_id and owner_id=auth.uid() for update;
 if not found then return jsonb_build_object('deleted',true); end if;
 if item.status<>'deleting' then raise exception 'Begin deletion first'; end if;
 if exists(select 1 from storage.objects where bucket_id='music' and name=item.object_path) then raise exception 'Storage cleanup required'; end if;
 delete from public.tracks where id=p_id;
 return jsonb_build_object('deleted',true);
end $$;
create function public.cancel_upload(p_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare locked_room uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 for locked_room in select id from public.rooms order by id for update loop null; end loop;
 perform 1 from public.tracks where id=p_id and owner_id=auth.uid() and status in ('pending','deleting') for update;
 if not found then raise exception 'Pending upload unavailable'; end if;
 return public.begin_track_deletion(p_id);
end $$;
create function public.cleanup_expired_uploads() returns jsonb language plpgsql security definer set search_path='' as $$
declare item uuid; result jsonb:='[]'::jsonb;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 for item in select id from public.tracks where owner_id=auth.uid() and (status='deleting' or (status='pending' and reserved_at<now()-interval '24 hours')) order by id loop
  result:=result||jsonb_build_array(public.begin_track_deletion(item));
 end loop;
 return result;
end $$;

-- Do not allow a deletion in progress to become playable again.
create or replace function public.finalize_upload(p_id uuid) returns void language plpgsql security definer set search_path='' as $$
declare item public.tracks; stored_size bigint; stored_type text;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 select * into item from public.tracks where id=p_id and owner_id=auth.uid() for update;
 if not found or item.status='deleting' then raise exception 'Upload unavailable'; end if;
 if item.status='ready' then return; end if;
 select (metadata->>'size')::bigint,metadata->>'mimetype' into stored_size,stored_type from storage.objects where bucket_id='music' and name=item.object_path;
 if stored_size is distinct from item.size_bytes or stored_type is distinct from 'audio/mpeg' then raise exception 'Uploaded object does not match reservation'; end if;
 update public.tracks set status='ready',created_at=now() where id=p_id;
end $$;

create function public.create_room(p_title text) returns jsonb language plpgsql security definer set search_path='' as $$
declare room_id uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 insert into public.rooms(creator_id,title) values(auth.uid(),trim(p_title)) returning id into room_id;
 insert into public.room_members values(room_id,auth.uid(),now());
 insert into public.room_playback(room_id) values(room_id);
 return public.get_room_snapshot(room_id);
end $$;
create function public.create_invitation(p_scope text,p_scope_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare token text := encode(extensions.gen_random_bytes(32),'hex'); expiry timestamptz:=now()+interval '24 hours';
begin
 if auth.uid() is null or not ((p_scope='library' and exists(select 1 from public.libraries where id=p_scope_id and owner_id=auth.uid())) or (p_scope='room' and exists(select 1 from public.rooms where id=p_scope_id and creator_id=auth.uid() and not closed))) then raise exception 'Invitation unavailable'; end if;
 insert into public.invitations values(p_scope,p_scope_id,extensions.digest(token,'sha256'),expiry,auth.uid()) on conflict(scope,scope_id) do update set token_hash=excluded.token_hash,expires_at=excluded.expires_at;
 return jsonb_build_object('token',token,'expires_at',expiry);
end $$;
create function public.revoke_invitation(p_scope text,p_scope_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
begin
 if auth.uid() is null or not ((p_scope='library' and exists(select 1 from public.libraries where id=p_scope_id and owner_id=auth.uid())) or (p_scope='room' and exists(select 1 from public.rooms where id=p_scope_id and creator_id=auth.uid()))) then raise exception 'Invitation unavailable'; end if;
 delete from public.invitations where scope=p_scope and scope_id=p_scope_id;
 return jsonb_build_object('revoked',true);
end $$;
create function public.join_library(p_token text) returns jsonb language plpgsql security definer set search_path='' as $$
declare lib uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 select scope_id into lib from public.invitations where scope='library' and token_hash=extensions.digest(p_token,'sha256') and expires_at>now() for share;
 if lib is null or not exists(select 1 from public.libraries where id=lib) then raise exception 'Invitation unavailable'; end if;
 insert into public.library_members(library_id,user_id) values(lib,auth.uid()) on conflict do nothing;
 return jsonb_build_object('library_id',lib);
end $$;
create function public.join_room(p_token text) returns jsonb language plpgsql security definer set search_path='' as $$
declare room_id uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 select scope_id into room_id from public.invitations where scope='room' and token_hash=extensions.digest(p_token,'sha256') and expires_at>now();
 perform 1 from public.rooms where id=room_id and not closed for update;
 if not found then raise exception 'Invitation unavailable'; end if;
 perform 1 from public.invitations where scope='room' and scope_id=room_id and token_hash=extensions.digest(p_token,'sha256') and expires_at>now() for share;
 if not found then raise exception 'Invitation unavailable'; end if;
 if not public.is_room_member(room_id) and (select count(*) from public.room_members where room_members.room_id=join_room.room_id)>=10 then raise exception 'Room full'; end if;
 insert into public.room_members(room_id,user_id) values(room_id,auth.uid()) on conflict do nothing;
 update public.room_playback set revision=revision+1 where room_playback.room_id=join_room.room_id;
 return public.get_room_snapshot(room_id);
end $$;
create function public.revoke_library_member(p_library_id uuid,p_user_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
begin
 if auth.uid() is null or not exists(select 1 from public.libraries where id=p_library_id and owner_id=auth.uid()) then raise exception 'Library unavailable'; end if;
 delete from public.library_members where library_id=p_library_id and user_id=p_user_id;
 return jsonb_build_object('revoked',true);
end $$;

create function public.share_track_to_room(p_room_id uuid,p_track_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
begin
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 perform 1 from public.rooms where id=p_room_id for update;
 if not public.is_room_member(p_room_id) or not exists(select 1 from public.tracks where id=p_track_id and owner_id=auth.uid() and status='ready') then raise exception 'Track unavailable'; end if;
 insert into public.room_track_grants values(p_room_id,p_track_id,auth.uid()) on conflict do nothing;
 return jsonb_build_object('track_id',p_track_id);
end $$;

-- Internal removal keeps playback anchored and removes unused grants in the same transaction.
create function public.remove_room_entries(p_room_id uuid,p_track_id uuid,p_entry_id uuid) returns void language plpgsql security definer set search_path='' as $$
declare p public.room_playback; old_position bigint; replacement uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 select * into p from public.room_playback where room_id=p_room_id;
 if exists(select 1 from public.queue_entries where id=p.entry_id and (track_id=p_track_id or id=p_entry_id)) then
  select position into old_position from public.queue_entries where id=p.entry_id;
  select id into replacement from public.queue_entries where room_id=p_room_id and position>old_position and not (track_id is not distinct from p_track_id or id is not distinct from p_entry_id) order by position limit 1;
  if replacement is null then
   select id into replacement from public.queue_entries where room_id=p_room_id and position<old_position and not (track_id is not distinct from p_track_id or id is not distinct from p_entry_id) order by position desc limit 1;
   p.playing:=false;
  end if;
  update public.room_playback set entry_id=replacement,position_ms=0,playing=p.playing and replacement is not null,anchor_time=clock_timestamp() where room_id=p_room_id;
 end if;
 delete from public.queue_entries where room_id=p_room_id and (track_id=p_track_id or id=p_entry_id);
 delete from public.room_track_grants g where g.room_id=p_room_id and not exists(select 1 from public.queue_entries q where q.room_id=p_room_id and q.track_id=g.track_id);
 update public.room_playback set revision=revision+1 where room_id=p_room_id;
end $$;
create function public.unshare_track_from_room(p_room_id uuid,p_track_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
begin
 perform 1 from public.rooms where id=p_room_id for update;
 if not public.is_room_member(p_room_id) or not exists(select 1 from public.tracks where id=p_track_id and owner_id=auth.uid()) then raise exception 'Track unavailable'; end if;
 perform public.remove_room_entries(p_room_id,p_track_id,null);
 delete from public.room_track_grants where room_id=p_room_id and track_id=p_track_id;
 return public.get_room_snapshot(p_room_id);
end $$;

do $$ declare t text; f record; begin
 foreach t in array array['library_members','rooms','room_members','room_track_grants','queue_entries','room_playback','invitations','room_commands'] loop
  execute format('alter table public.%I enable row level security',t);
  execute format('revoke all on public.%I from anon,authenticated',t);
 end loop;
 -- Only this migration's functions; earlier upload RPC grants remain in place.
 for f in select p.oid::regprocedure as signature,p.proname from pg_proc p join pg_namespace n on n.oid=p.pronamespace where n.nspname='public' and p.proname in ('is_room_member','can_read_room','can_insert_music','can_read_library','can_read_track','get_room_snapshot','create_room','create_invitation','revoke_invitation','join_library','join_room','revoke_library_member','share_track_to_room','remove_room_entries','unshare_track_from_room','apply_room_command','leave_room','close_room','begin_track_deletion','finalize_track_deletion','cancel_upload','cleanup_expired_uploads') loop
  execute format('revoke all on function %s from public,anon,authenticated',f.signature);
  if f.proname<>'remove_room_entries' then execute format('grant execute on function %s to authenticated',f.signature); end if;
 end loop;
end $$;
grant select on public.library_members,public.rooms,public.room_members,public.room_playback,public.queue_entries,public.room_track_grants to authenticated;
create policy library_members_read on public.library_members for select to authenticated using(user_id=auth.uid() or exists(select 1 from public.libraries where id=library_id and owner_id=auth.uid()));
create policy rooms_member_read on public.rooms for select to authenticated using(public.can_read_room(id));
create policy room_members_read on public.room_members for select to authenticated using(public.is_room_member(room_id));
create policy room_playback_read on public.room_playback for select to authenticated using(public.can_read_room(room_id));
create policy queue_entries_read on public.queue_entries for select to authenticated using(public.is_room_member(room_id));
create policy room_grants_read on public.room_track_grants for select to authenticated using(public.is_room_member(room_id));
do $$ begin
 if exists(select 1 from pg_publication where pubname='supabase_realtime') and not exists(select 1 from pg_publication_tables where pubname='supabase_realtime' and schemaname='public' and tablename='room_playback') then
  alter publication supabase_realtime add table public.room_playback;
 end if;
end $$;

