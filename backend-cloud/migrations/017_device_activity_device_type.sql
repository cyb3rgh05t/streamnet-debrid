-- A device keeps its platform and type in the activity history, so the "used devices" chart still knows what a
-- device was after it has been removed from the device list.
alter table device_activity_daily
  add column if not exists platform text,
  add column if not exists device_type text;

-- Fill in what is already known: first from the current device list ...
update device_activity_daily activity
   set platform = presence.platform, device_type = presence.device_type
  from device_presence presence
 where presence.account_id = activity.account_id
   and presence.install_id = activity.install_id
   and activity.platform is null;

-- ... then, for devices that are gone from the list, from their newest app-start event.
with newest_event as (
  select distinct on (install_id) install_id, platform, device_type
    from app_usage_events
   where coalesce(install_id, '') <> '' and coalesce(platform, '') <> '' and coalesce(device_type, '') <> ''
   order by install_id, created_at desc
)
update device_activity_daily activity
   set platform = newest_event.platform, device_type = newest_event.device_type
  from newest_event
 where newest_event.install_id = activity.install_id
   and activity.platform is null;
