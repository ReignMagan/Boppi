-- All track/room/playlist mutations use advisory lock 790162001 first.
create table public.playlists (
 id uuid primary key default gen_random_uuid(), owner_id uuid not null references auth.users on delete cascade,
 title text not null check(title=trim(title) and length(title) between 1 and 100), revision bigint not null default 0 check(revision>=0),
 created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create index playlists_owner on public.playlists(owner_id,created_at);
create table public.playlist_entries (
 id uuid primary key default gen_random_uuid(), playlist_id uuid not null references public.playlists on delete cascade,
 track_id uuid not null references public.tracks on delete cascade, position integer not null check(position between 1 and 500),
 unique(playlist_id,track_id), unique(playlist_id,position) deferrable initially deferred
);
create index playlist_entries_track on public.playlist_entries(track_id);
alter table public.playlists enable row level security;
alter table public.playlist_entries enable row level security;
revoke all on public.playlists,public.playlist_entries from anon,authenticated;
grant select on public.playlists,public.playlist_entries to authenticated;
create policy playlists_owner_read on public.playlists for select to authenticated using(owner_id=auth.uid());
create policy playlist_entries_owner_read on public.playlist_entries for select to authenticated using(exists(select 1 from public.playlists p where p.id=playlist_id and p.owner_id=auth.uid()));

create function public.get_playlist_detail(p_playlist_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare result jsonb;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 select to_jsonb(p)||jsonb_build_object(
 'song_count',(select count(*) from public.playlist_entries e where e.playlist_id=p.id),
 'duration_ms',(select coalesce(sum(t.duration_ms),0) from public.playlist_entries e join public.tracks t on t.id=e.track_id where e.playlist_id=p.id),
 'entries',coalesce((select jsonb_agg(jsonb_build_object('entry_id',e.id,'track_id',t.id,'position',e.position,'title',t.title,'artist',t.artist,'duration_ms',t.duration_ms,'object_path',t.object_path,'owner_id',t.owner_id,'library_id',t.library_id,'status',t.status,'available',t.status='ready') order by e.position) from public.playlist_entries e join public.tracks t on t.id=e.track_id where e.playlist_id=p.id),'[]'::jsonb)) into result
 from public.playlists p where p.id=p_playlist_id and p.owner_id=auth.uid();
 if result is null then raise exception 'Playlist unavailable' using errcode='BP001'; end if;
 return result;
end $$;
create function public.list_playlists() returns jsonb language plpgsql security definer set search_path='' as $$
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 return coalesce((select jsonb_agg(to_jsonb(p)||jsonb_build_object('song_count',(select count(*) from public.playlist_entries e where e.playlist_id=p.id),'duration_ms',(select coalesce(sum(t.duration_ms),0) from public.playlist_entries e join public.tracks t on t.id=e.track_id where e.playlist_id=p.id)) order by p.created_at,p.id) from public.playlists p where p.owner_id=auth.uid()),'[]'::jsonb);
end $$;

-- Internal helper; the RPC already holds the playlist and advisory locks.
create function public.replace_playlist_entries(p_playlist_id uuid,p_track_ids uuid[]) returns void language plpgsql security definer set search_path='' as $$
begin
 if auth.uid() is null or not exists(select 1 from public.playlists where id=p_playlist_id and owner_id=auth.uid()) then raise exception 'Playlist unavailable' using errcode='BP001'; end if;
 if p_track_ids is null or coalesce(array_ndims(p_track_ids),1)<>1 or cardinality(p_track_ids)>500 or cardinality(p_track_ids)<>(select count(distinct x) from unnest(p_track_ids) x) then raise exception 'Invalid playlist tracks'; end if;
 perform 1 from public.tracks where id=any(p_track_ids) order by id for share;
 if exists(select 1 from unnest(p_track_ids) x where not exists(select 1 from public.tracks t where t.id=x and t.owner_id=auth.uid() and t.status='ready')) then raise exception 'Track unavailable' using errcode='BP001'; end if;
 delete from public.playlist_entries where playlist_id=p_playlist_id and not(track_id=any(p_track_ids));
 insert into public.playlist_entries(playlist_id,track_id,position) select p_playlist_id,x.id,x.position::integer from unnest(p_track_ids) with ordinality x(id,position)
 on conflict(playlist_id,track_id) do update set position=excluded.position;
end $$;
create function public.create_playlist(p_title text,p_track_ids uuid[] default '{}'::uuid[]) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_id uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 insert into public.playlists(owner_id,title) values(auth.uid(),trim(p_title)) returning id into v_id;
 perform public.replace_playlist_entries(v_id,p_track_ids);
 return public.get_playlist_detail(v_id)||jsonb_build_object('conflict',false);
end $$;
create function public.rename_playlist(p_playlist_id uuid,p_expected_revision bigint,p_title text) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_revision bigint;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 select revision into v_revision from public.playlists where id=p_playlist_id and owner_id=auth.uid() for update;
 if not found then raise exception 'Playlist unavailable' using errcode='BP001'; end if;
 if p_expected_revision is distinct from v_revision then return public.get_playlist_detail(p_playlist_id)||jsonb_build_object('conflict',true); end if;
 update public.playlists set title=trim(p_title),revision=revision+1,updated_at=clock_timestamp() where id=p_playlist_id;
 return public.get_playlist_detail(p_playlist_id)||jsonb_build_object('conflict',false);
end $$;
create function public.set_playlist_entries(p_playlist_id uuid,p_expected_revision bigint,p_track_ids uuid[]) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_revision bigint;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 select revision into v_revision from public.playlists where id=p_playlist_id and owner_id=auth.uid() for update;
 if not found then raise exception 'Playlist unavailable' using errcode='BP001'; end if;
 if p_expected_revision is distinct from v_revision then return public.get_playlist_detail(p_playlist_id)||jsonb_build_object('conflict',true); end if;
 perform public.replace_playlist_entries(p_playlist_id,p_track_ids);
 update public.playlists set revision=revision+1,updated_at=clock_timestamp() where id=p_playlist_id;
 return public.get_playlist_detail(p_playlist_id)||jsonb_build_object('conflict',false);
end $$;
create function public.delete_playlist(p_playlist_id uuid,p_expected_revision bigint default null) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_revision bigint;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 select revision into v_revision from public.playlists where id=p_playlist_id and owner_id=auth.uid() for update;
 if not found then return jsonb_build_object('deleted',true); end if;
 if p_expected_revision is distinct from v_revision then return public.get_playlist_detail(p_playlist_id)||jsonb_build_object('conflict',true); end if;
 delete from public.playlists where id=p_playlist_id;
 return jsonb_build_object('deleted',true);
end $$;

-- BEFORE DELETE sees references before the track FK cascade removes them.
create function public.track_deleted_playlist_revision() returns trigger language plpgsql security definer set search_path='' as $$
begin
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 update public.playlists set revision=revision+1,updated_at=clock_timestamp() where id in (select playlist_id from public.playlist_entries where track_id=old.id);
 return old;
end $$;
create trigger track_deleted_playlists before delete on public.tracks for each row execute function public.track_deleted_playlist_revision();
create or replace function public.apply_room_command(p_room_id uuid,p_request_id uuid,p_expected_revision bigint,p_action text,p_payload jsonb default '{}'::jsonb) returns jsonb language plpgsql security definer set search_path='' as $$
declare p public.room_playback; result jsonb; prior public.room_commands; item public.queue_entries; target uuid; duration bigint; pos bigint; current_order bigint; ids uuid[]; n integer; v_playlist public.playlists; v_tracks uuid[]; v_track uuid; v_added integer:=0;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 perform 1 from public.rooms where id=p_room_id for update;
 if not public.is_room_member(p_room_id) then raise exception 'Room unavailable'; end if;
 if p_request_id is null then raise exception 'Request ID required'; end if;
 select * into prior from public.room_commands where room_id=p_room_id and request_id=p_request_id;
 if found then
  if prior.user_id<>auth.uid() then raise exception 'Request ID conflict'; end if;
  return public.get_room_snapshot(p_room_id)||jsonb_build_object('deduplicated',true)||case when prior.result ? 'added_count' then jsonb_build_object('added_count',prior.result->'added_count') else '{}'::jsonb end;
 end if;
 select * into p from public.room_playback where room_id=p_room_id;
 if p_expected_revision is distinct from p.revision then return public.get_room_snapshot(p_room_id)||jsonb_build_object('conflict',true); end if;
 select q.position,t.duration_ms into current_order,duration from public.queue_entries q join public.tracks t on t.id=q.track_id where q.id=p.entry_id;
 pos:=least(coalesce(duration,0),p.position_ms+case when p.playing then greatest(0,(extract(epoch from(clock_timestamp()-p.anchor_time))*1000)::bigint) else 0 end);
 if p_action='append_playlist' then
  select * into v_playlist from public.playlists where id=(p_payload->>'playlist_id')::uuid and owner_id=auth.uid() for update;
  if not found then raise exception 'Playlist unavailable' using errcode='BP001'; end if;
  if (p_payload->>'playlist_revision')::bigint is distinct from v_playlist.revision then return public.get_room_snapshot(p_room_id)||jsonb_build_object('conflict',false,'playlist_conflict',true); end if;
  select array_agg(track_id order by position) into v_tracks from public.playlist_entries where playlist_id=v_playlist.id;
  v_added:=coalesce(cardinality(v_tracks),0);
  if v_added=0 then raise exception 'Playlist empty' using errcode='BP002'; end if;
  if v_added>500 or (select count(*) from public.queue_entries where room_id=p_room_id)+v_added>500 then raise exception 'Queue capacity exceeded' using errcode='BP003'; end if;
  perform 1 from public.tracks where id=any(v_tracks) order by id for share;
  if exists(select 1 from unnest(v_tracks) x where not exists(select 1 from public.tracks t where t.id=x and t.owner_id=auth.uid() and t.status='ready')) then raise exception 'Track unavailable' using errcode='BP001'; end if;
  select coalesce(max(position),0) into current_order from public.queue_entries where room_id=p_room_id;
  foreach v_track in array v_tracks loop
   perform public.share_track_to_room(p_room_id,v_track);
   current_order:=current_order+1;
   insert into public.queue_entries(room_id,track_id,position,added_by) values(p_room_id,v_track,current_order,auth.uid()) returning id into target;
   if p.entry_id is null then
    update public.room_playback set entry_id=target,position_ms=0,anchor_time=clock_timestamp(),playing=false where room_id=p_room_id;
    p.entry_id:=target;
   end if;
  end loop;
 elsif p_action='append' then
  if (select count(*) from public.queue_entries where room_id=p_room_id)>=500 then raise exception 'Queue capacity exceeded' using errcode='BP003'; end if;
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
 if p_action='append_playlist' then result:=result||jsonb_build_object('added_count',v_added); end if;
 insert into public.room_commands values(p_room_id,p_request_id,auth.uid(),result);
 return result;
end $$;


do $$ declare f record; begin
 for f in select p.oid::regprocedure as signature,p.proname from pg_proc p join pg_namespace n on n.oid=p.pronamespace where n.nspname='public' and p.proname in ('get_playlist_detail','list_playlists','replace_playlist_entries','create_playlist','rename_playlist','set_playlist_entries','delete_playlist','track_deleted_playlist_revision','apply_room_command') loop
  execute format('revoke all on function %s from public,anon,authenticated',f.signature);
  if f.proname not in ('replace_playlist_entries','track_deleted_playlist_revision') then execute format('grant execute on function %s to authenticated',f.signature); end if;
 end loop;
end $$;
