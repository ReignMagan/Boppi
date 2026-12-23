-- Owner deletion also cascades playlists; do not update rows that cascade is removing.
create or replace function public.track_deleted_playlist_revision() returns trigger language plpgsql security definer set search_path='' as $$
begin
 perform pg_catalog.pg_advisory_xact_lock(790162001);
 update public.playlists set revision=revision+1,updated_at=clock_timestamp()
 where id in (select playlist_id from public.playlist_entries where track_id=old.id)
 and exists(select 1 from auth.users u where u.id=playlists.owner_id);
 return old;
end $$;
revoke all on function public.track_deleted_playlist_revision() from public,anon,authenticated;
