begin;
alter table private.operation_keys drop constraint operation_keys_operation_check;
alter table private.operation_keys add constraint operation_keys_operation_check check(operation in
 ('upsert_profile','request_account_deletion','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar',
  'register_installation','revoke_installation','open_conversation','offer_viewing_slot','accept_viewing_slot','cancel_viewing','resolve_viewing',
  'submit_rental_request','decide_rental_request','withdraw_rental_request','submit_message_report',
  'save_external_contact','invite_tenancy_link','claim_tenancy_invite','start_tenancy','rehold_tenancy','release_tenancy_hold','cancel_pre_handover',
  'offer_agreement','accept_agreement','decline_agreement','record_external_acceptance','prepare_move_in','confirm_handover','begin_tenancy_evidence',
  'record_meter_reading','replace_room_meter','draft_invoice','issue_invoice','void_invoice','begin_payment_proof','submit_payment_claim','withdraw_payment_claim','reject_payment','post_payment','reverse_payment','record_deposit_entry','reverse_deposit_entry',
  'open_maintenance','transition_maintenance','offer_renewal','schedule_checkout','withdraw_checkout','prepare_move_out','confirm_move_out','begin_operations_evidence','propose_settlement','finalize_settlement'));
alter table private.audit_events drop constraint audit_events_action_check;
alter table private.audit_events add constraint audit_events_action_check check(action in
 ('account_created','profile_updated','account_deletion_requested','create_property','update_property','save_room','archive_asset','change_property_membership','transfer_property',
  'save_listing','submit_listing','pause_listing','archive_listing','set_favorite','begin_upload','submit_report','submit_verification','moderate_resource','set_profile_avatar','expire_listing','finalize_media','read_moderation_evidence',
  'mark_notification_read','register_installation','revoke_installation','open_conversation','send_message','close_conversation','offer_viewing_slot',
  'accept_viewing_slot','cancel_viewing','resolve_viewing','expire_viewing','submit_rental_request','decide_rental_request','withdraw_rental_request','expire_rental_request','submit_message_report',
  'save_external_contact','invite_tenancy_link','set_tenancy_invite_digest','claim_tenancy_invite','start_tenancy','rehold_tenancy','release_tenancy_hold','cancel_pre_handover',
  'expire_tenancy_holds','offer_agreement','accept_agreement','decline_agreement','record_external_acceptance','prepare_move_in','confirm_handover','begin_tenancy_evidence','read_tenancy_evidence',
  'record_meter_reading','replace_room_meter','draft_invoice','issue_invoice','void_invoice','begin_payment_proof','submit_payment_claim','withdraw_payment_claim','reject_payment','post_payment','reverse_payment','record_deposit_entry','reverse_deposit_entry','read_payment_proof',
  'open_maintenance','transition_maintenance','offer_renewal','schedule_checkout','withdraw_checkout','prepare_move_out','confirm_move_out','begin_operations_evidence','propose_settlement','finalize_settlement','expire_renewal','read_operations_evidence'));
alter table private.audit_events drop constraint audit_events_resource_kind_check;
alter table private.audit_events add constraint audit_events_resource_kind_check check(resource_kind in
 ('property','room','membership','transfer','listing','report','verification','media','conversation','message','viewing','rental_request','contact','tenancy','invoice','meter','payment','payment_claim','deposit','maintenance','settlement'));
alter policy tenancy_audit on private.audit_events with check(
  (actor_account_id=private.current_account_id() and action in ('save_external_contact','invite_tenancy_link','claim_tenancy_invite',
    'start_tenancy','rehold_tenancy','release_tenancy_hold','cancel_pre_handover','offer_agreement','accept_agreement','decline_agreement',
    'record_external_acceptance','prepare_move_in','confirm_handover','begin_tenancy_evidence','read_tenancy_evidence',
    'open_maintenance','transition_maintenance','offer_renewal','schedule_checkout','withdraw_checkout','prepare_move_out',
    'confirm_move_out','begin_operations_evidence','read_operations_evidence'))
  or (actor_account_id is null and action in ('expire_tenancy_holds','set_tenancy_invite_digest','expire_renewal')));
alter policy finance_audit on private.audit_events with check(actor_account_id=private.current_account_id()
  and action in ('record_meter_reading','replace_room_meter','draft_invoice','issue_invoice','void_invoice','begin_payment_proof','submit_payment_claim',
    'withdraw_payment_claim','reject_payment','post_payment','reverse_payment','record_deposit_entry','reverse_deposit_entry','read_payment_proof',
    'propose_settlement','finalize_settlement'));
commit;
