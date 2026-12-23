-- Local variables need distinct names; function-name qualification only resolves parameters.
create or replace function public.join_room(p_token text) returns jsonb language plpgsql security definer set search_path='' as $$
declare v_room_id uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 select scope_id into v_room_id from public.invitations where scope='room' and token_hash=extensions.digest(p_token,'sha256') and expires_at>now();
 perform 1 from public.rooms where id=v_room_id and not closed for update;
 if not found then raise exception 'Invitation unavailable'; end if;
 perform 1 from public.invitations where scope='room' and scope_id=v_room_id and token_hash=extensions.digest(p_token,'sha256') and expires_at>now() for share;
 if not found then raise exception 'Invitation unavailable'; end if;
 if not public.is_room_member(v_room_id) and (select count(*) from public.room_members where room_id=v_room_id)>=10 then raise exception 'Room full'; end if;
 insert into public.room_members(room_id,user_id) values(v_room_id,auth.uid()) on conflict do nothing;
 update public.room_playback set revision=revision+1 where room_id=v_room_id;
 return public.get_room_snapshot(v_room_id);
end $$;

create or replace function public.begin_track_deletion(p_id uuid) returns jsonb language plpgsql security definer set search_path='' as $$
declare item public.tracks; v_room_id uuid;
begin
 if auth.uid() is null then raise exception 'Authentication required'; end if;
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 select * into item from public.tracks where id=p_id and owner_id=auth.uid();
 if not found then return jsonb_build_object('deleted',true); end if;
 for v_room_id in select id from public.rooms order by id for update loop
  if exists(select 1 from public.queue_entries where room_id=v_room_id and track_id=p_id) then perform public.remove_room_entries(v_room_id,p_id,null); end if;
 end loop;
 select * into item from public.tracks where id=p_id and owner_id=auth.uid() for update;
 if not found then return jsonb_build_object('deleted',true); end if;
 update public.tracks set status='deleting' where id=p_id returning * into item;
 delete from public.room_track_grants where track_id=p_id;
 return to_jsonb(item);
end $$;
revoke all on function public.join_room(text),public.begin_track_deletion(uuid) from public,anon;
grant execute on function public.join_room(text),public.begin_track_deletion(uuid) to authenticated;
