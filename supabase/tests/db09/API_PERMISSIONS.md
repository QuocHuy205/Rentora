# Rentora DB-09 · Quyền thực thi API

Hai lane local có cùng catalog. Cột quyền ghi EXECUTE đối với hàm và SELECT đối với view. Dấu gạch ngang biểu thị role không có quyền tương ứng.

Các adapter tương thích Hosted nằm trong `private`, do `postgres` sở hữu, với `SECURITY DEFINER` và `search_path=''`. `auth_verified_subject(text)` chỉ cấp cho `rentora_identity_read`. `auth_request_uid()` và `auth_recent_proof()` chỉ cấp cho `rentora_identity_command`. `property_aal2()` giữ EXECUTE cho `rentora_property_command` và `rentora_publication`. Ba hàm phát Broadcast chỉ thông qua trigger. `anon`, `authenticated` và `service_role` đều thiếu EXECUTE trực tiếp trên các adapter này.

| Contract | Owner | anon | authenticated | service_role |
| --- | --- | --- | --- | --- |
| `api.accept_agreement(p_agreement_version_id uuid, p_terms_hash text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.accept_viewing_slot(p_appointment_id uuid, p_proposed_slot_id uuid, p_expected_version bigint, p_idempotency_key uuid, p_share_exact_address boolean)` | rentora_communication | - | yes | - |
| `api.amenities [v]` | postgres | yes | yes | - |
| `api.archive_asset(p_property_id uuid, p_kind text, p_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_property_command | - | yes | - |
| `api.archive_listing(p_listing_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.areas [v]` | postgres | yes | yes | - |
| `api.authorize_media_read(p_asset_id uuid)` | rentora_publication | yes | yes | - |
| `api.begin_operations_evidence(p_tenancy_id uuid, p_purpose text, p_mime text, p_bytes integer, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.begin_payment_proof(p_invoice_id uuid, p_mime text, p_bytes integer, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.begin_tenancy_evidence(p_tenancy_id uuid, p_purpose text, p_mime text, p_bytes integer, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.begin_upload(p_purpose text, p_property_id uuid, p_listing_id uuid, p_mime text, p_bytes integer, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.cancel_pre_handover(p_tenancy_id uuid, p_reason text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.cancel_viewing(p_appointment_id uuid, p_expected_version bigint, p_idempotency_key uuid, p_reason text)` | rentora_communication | - | yes | - |
| `api.change_property_membership(p_property_id uuid, p_account_id uuid, p_active boolean, p_can_manage_rooms boolean, p_can_manage_listings boolean, p_can_manage_finances boolean, p_expected_version bigint, p_idempotency_key uuid)` | rentora_property_command | - | yes | - |
| `api.claim_invitation_email(p_limit integer)` | rentora_tenancy | - | - | yes |
| `api.claim_media_cleanup(p_limit integer)` | rentora_publication | - | - | yes |
| `api.claim_media_finalize(p_asset_id uuid, p_actor uuid)` | rentora_publication | - | - | yes |
| `api.claim_notification_outbox(p_limit integer)` | rentora_communication | - | - | yes |
| `api.claim_tenancy_invite(p_token text, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.close_conversation(p_conversation_id uuid)` | rentora_communication | - | - | yes |
| `api.complete_media(p_asset_id uuid, p_actor uuid, p_ready_mime text, p_ready_bytes integer, p_sha256 text, p_rejected boolean, p_lease_id uuid)` | rentora_publication | - | - | yes |
| `api.confirm_handover(p_tenancy_id uuid, p_handover_id uuid, p_evidence_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.confirm_move_out(p_tenancy_id uuid, p_proposal_id uuid, p_evidence_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.create_property(p_name text, p_area_code text, p_address_exact text, p_idempotency_key uuid, p_status text)` | rentora_property_command | - | yes | - |
| `api.decide_rental_request(p_request_id uuid, p_action text, p_expected_version bigint, p_idempotency_key uuid, p_reason text)` | rentora_communication | - | yes | - |
| `api.decline_agreement(p_agreement_version_id uuid, p_terms_hash text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.draft_invoice(p_tenancy_id uuid, p_period_start_on date, p_due_on date, p_supersedes_id uuid, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.expire_initial_agreement(p_agreement_id uuid)` | rentora_tenancy | - | - | yes |
| `api.expire_listing(p_listing_id uuid)` | rentora_publication | - | - | yes |
| `api.expire_renewal(p_agreement_id uuid)` | rentora_tenancy | - | - | yes |
| `api.expire_rental_request(p_request_id uuid)` | rentora_communication | - | - | yes |
| `api.expire_tenancy_holds(p_property_id uuid, p_room_id uuid)` | rentora_tenancy | - | - | yes |
| `api.expire_tenancy_invitation(p_invite_id uuid)` | rentora_tenancy | - | - | yes |
| `api.expire_verification(p_case_id uuid)` | rentora_publication | - | - | yes |
| `api.expire_viewing(p_appointment_id uuid)` | rentora_communication | - | - | yes |
| `api.finalize_settlement(p_settlement_id uuid, p_snapshot_hash text, p_expected_version bigint, p_evidence_asset_id uuid, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.finish_invitation_email(p_invite_id uuid, p_lease_id uuid, p_outcome text)` | rentora_tenancy | - | - | yes |
| `api.finish_media_cleanup(p_asset_id uuid, p_lease_id uuid)` | rentora_publication | - | - | yes |
| `api.finish_notification_outbox(p_outbox_id uuid, p_lease_id uuid, p_outcome text)` | rentora_communication | - | - | yes |
| `api.get_checkout(p_tenancy_id uuid, p_before_version integer, p_limit integer)` | rentora_tenancy | - | yes | - |
| `api.get_consented_push_delivery(p_outbox_id uuid, p_lease_id uuid, p_app_variant text, p_after_id uuid, p_installation_id uuid, p_generation bigint)` | rentora_communication | - | - | yes |
| `api.get_conversation_messages(p_conversation_id uuid, p_before_seq bigint, p_after_seq bigint, p_limit integer)` | rentora_communication | - | yes | - |
| `api.get_invoice(p_invoice_id uuid)` | rentora_finance | - | yes | - |
| `api.get_maintenance(p_ticket_id uuid, p_after_version bigint, p_limit integer)` | rentora_tenancy | - | yes | - |
| `api.get_managed_listing(p_listing_id uuid)` | rentora_publication | - | yes | - |
| `api.get_message_report_evidence(p_report_id uuid)` | rentora_publication | - | yes | - |
| `api.get_moderation_case(p_kind text, p_id uuid)` | rentora_publication | - | yes | - |
| `api.get_notification_delivery(p_outbox_id uuid, p_lease_id uuid, p_app_variant text)` | rentora_communication | - | - | yes |
| `api.get_property(p_property_id uuid)` | rentora_property_read | - | yes | - |
| `api.get_property_members(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_property_read | - | yes | - |
| `api.get_rental_request(p_request_id uuid)` | rentora_communication | - | yes | - |
| `api.get_settlement(p_settlement_id uuid)` | rentora_finance | - | yes | - |
| `api.get_tenancy(p_tenancy_id uuid)` | rentora_tenancy | - | yes | - |
| `api.get_viewing(p_appointment_id uuid)` | rentora_communication | - | yes | - |
| `api.get_viewing_directions(p_appointment_id uuid)` | rentora_communication | - | yes | - |
| `api.has_deletion_requests_on_hold()` | rentora_operations | - | - | yes |
| `api.invalidate_installation(p_id uuid, p_generation bigint, p_token text)` | rentora_communication | - | - | yes |
| `api.invite_tenancy_link(p_tenancy_id uuid, p_action text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.issue_invoice(p_invoice_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.list_billing_meters(p_tenancy_id uuid, p_after uuid, p_limit integer)` | rentora_finance | - | yes | - |
| `api.list_deposit_entries(p_tenancy_id uuid, p_after uuid, p_limit integer)` | rentora_finance | - | yes | - |
| `api.list_due_operations(p_kind text, p_limit integer)` | rentora_operations | - | - | yes |
| `api.list_external_contacts(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_tenancy | - | yes | - |
| `api.list_invoice_payments(p_invoice_id uuid, p_after uuid, p_limit integer)` | rentora_finance | - | yes | - |
| `api.list_invoices(p_tenancy_id uuid, p_after uuid, p_limit integer)` | rentora_finance | - | yes | - |
| `api.list_maintenance(p_tenancy_id uuid, p_after uuid, p_limit integer)` | rentora_tenancy | - | yes | - |
| `api.list_managed_listings(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_publication | - | yes | - |
| `api.list_meter_readings(p_tenancy_id uuid, p_meter_id uuid, p_before_on date, p_before_id uuid, p_limit integer)` | rentora_finance | - | yes | - |
| `api.list_my_conversations(p_before_at timestamp with time zone, p_before_id uuid, p_limit integer)` | rentora_communication | - | yes | - |
| `api.list_my_notifications(p_before_at timestamp with time zone, p_before_id uuid, p_limit integer)` | rentora_communication | - | yes | - |
| `api.list_my_reports(p_after uuid, p_limit integer)` | rentora_publication | - | yes | - |
| `api.list_properties(p_after uuid, p_limit integer)` | rentora_property_read | - | yes | - |
| `api.list_property_transfers(p_after uuid, p_limit integer)` | rentora_property_read | - | yes | - |
| `api.list_property_verifications(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_publication | - | yes | - |
| `api.list_rental_requests(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_communication | - | yes | - |
| `api.list_rooms(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_property_read | - | yes | - |
| `api.list_settlements(p_tenancy_id uuid, p_before_revision integer, p_limit integer)` | rentora_finance | - | yes | - |
| `api.list_tenancies(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_tenancy | - | yes | - |
| `api.list_tenancy_agreements(p_tenancy_id uuid, p_before_version integer, p_limit integer)` | rentora_tenancy | - | yes | - |
| `api.list_viewings(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_communication | - | yes | - |
| `api.listing_detail [v]` | postgres | yes | yes | - |
| `api.mark_conversation_read(p_conversation_id uuid, p_last_seen_seq bigint)` | rentora_communication | - | yes | - |
| `api.mark_notification_read(p_notification_id uuid)` | rentora_communication | - | yes | - |
| `api.me [v]` | postgres | - | yes | - |
| `api.media_storage_target(p_asset_id uuid)` | rentora_publication | - | - | yes |
| `api.media_upload_source(p_asset_id uuid)` | rentora_publication | - | yes | - |
| `api.moderate_resource(p_kind text, p_id uuid, p_action text, p_reason_code text, p_internal_note text, p_expires_at timestamp with time zone, p_expected_version bigint, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.moderation_queue(p_after uuid, p_limit integer)` | rentora_publication | - | yes | - |
| `api.my_conversations [v]` | rentora_communication | - | yes | - |
| `api.my_favorites [v]` | postgres | - | yes | - |
| `api.my_notifications [v]` | rentora_communication | - | yes | - |
| `api.offer_agreement(p_tenancy_id uuid, p_rent_vnd bigint, p_deposit_vnd bigint, p_billing_day smallint, p_fee_terms jsonb, p_terms_note text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.offer_renewal(p_tenancy_id uuid, p_end_on date, p_rent_vnd bigint, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.offer_viewing_slot(p_starts_at timestamp with time zone, p_ends_at timestamp with time zone, p_expected_version bigint, p_idempotency_key uuid, p_appointment_id uuid, p_listing_id uuid, p_share_exact_address boolean)` | rentora_communication | - | yes | - |
| `api.open_conversation(p_listing_id uuid, p_idempotency_key uuid)` | rentora_communication | - | yes | - |
| `api.open_maintenance(p_tenancy_id uuid, p_title text, p_description text, p_evidence_asset_id uuid, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.pause_listing(p_listing_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.post_payment(p_invoice_id uuid, p_client_receipt_id uuid, p_amount_vnd bigint, p_method text, p_claim_id uuid, p_paid_at timestamp with time zone, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.prepare_invitation_email(p_invite_id uuid, p_lease_id uuid, p_digest text)` | rentora_tenancy | - | - | yes |
| `api.prepare_move_in(p_tenancy_id uuid, p_effective_at timestamp with time zone, p_checklist_complete boolean, p_electricity numeric, p_water numeric, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.prepare_move_out(p_tenancy_id uuid, p_schedule_id uuid, p_effective_at timestamp with time zone, p_checklist_complete boolean, p_readings jsonb, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.property_stats(p_property_id uuid, p_from_on date, p_to_on date)` | rentora_finance | - | yes | - |
| `api.propose_settlement(p_tenancy_id uuid, p_publish boolean, p_expected_version integer, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.record_deposit_entry(p_tenancy_id uuid, p_kind text, p_method text, p_amount_vnd bigint, p_reference text, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.record_external_acceptance(p_agreement_version_id uuid, p_terms_hash text, p_evidence_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.record_meter_reading(p_tenancy_id uuid, p_meter_id uuid, p_read_on date, p_value numeric, p_supersedes_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.register_installation(p_installation_id uuid, p_app_variant text, p_fcm_token text, p_idempotency_key uuid)` | rentora_communication | - | yes | - |
| `api.rehold_tenancy(p_tenancy_id uuid, p_start_on date, p_end_on date, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.reject_payment(p_claim_id uuid, p_reason text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.release_media_finalize(p_asset_id uuid, p_lease_id uuid)` | rentora_publication | - | - | yes |
| `api.release_tenancy_hold(p_tenancy_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.replace_room_meter(p_tenancy_id uuid, p_meter_id uuid, p_read_on date, p_closing_value numeric, p_opening_value numeric, p_serial text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.request_account_deletion(p_confirm boolean, p_expected_version bigint, p_idempotency_key uuid)` | rentora_identity_command | - | yes | - |
| `api.reserve_media_signature(p_asset_id uuid)` | rentora_publication | - | - | yes |
| `api.resolve_viewing(p_appointment_id uuid, p_action text, p_expected_version bigint, p_idempotency_key uuid, p_reason text)` | rentora_communication | - | yes | - |
| `api.reverse_deposit_entry(p_entry_id uuid, p_reason text, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.reverse_payment(p_payment_id uuid, p_reason text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.revoke_installation(p_installation_id uuid, p_app_variant text, p_expected_generation bigint, p_idempotency_key uuid)` | rentora_communication | - | yes | - |
| `api.room_references(p_property_id uuid, p_after uuid, p_limit integer)` | rentora_property_read | - | yes | - |
| `api.save_external_contact(p_property_id uuid, p_contact_id uuid, p_name text, p_phone text, p_email text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.save_listing(p_property_id uuid, p_room_id uuid, p_listing_id uuid, p_title text, p_description text, p_rent_vnd bigint, p_deposit_vnd bigint, p_available_from_on date, p_fees jsonb, p_amenity_codes text[], p_photo_asset_ids uuid[], p_expected_version bigint, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.save_room(p_property_id uuid, p_room_id uuid, p_code text, p_name text, p_floor smallint, p_room_type text, p_capacity smallint, p_area_m2 numeric, p_status text, p_reason text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_property_command | - | yes | - |
| `api.schedule_checkout(p_tenancy_id uuid, p_scheduled_on date, p_note text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.search_listings(p_area_codes text[], p_rent_min bigint, p_rent_max bigint, p_room_type text, p_amenity_codes text[], p_desired_start_on date, p_sort text, p_cursor text, p_limit integer, p_min_area_m2 numeric)` | rentora_publication | yes | yes | - |
| `api.send_message(p_conversation_id uuid, p_client_message_id uuid, p_text text)` | rentora_communication | - | yes | - |
| `api.set_favorite(p_listing_id uuid, p_saved boolean, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.set_profile_avatar(p_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_identity_command | - | yes | - |
| `api.set_push_consent(p_id uuid, p_generation bigint, p_allowed boolean)` | rentora_communication | - | yes | - |
| `api.set_tenancy_invite_digest(p_invite_id uuid, p_digest text)` | rentora_tenancy | - | - | yes |
| `api.start_tenancy(p_property_id uuid, p_room_id uuid, p_request_id uuid, p_contact_id uuid, p_start_on date, p_end_on date, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.submit_listing(p_listing_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.submit_message_report(p_message_id uuid, p_reason_code text, p_idempotency_key uuid, p_note text)` | rentora_publication | - | yes | - |
| `api.submit_payment_claim(p_invoice_id uuid, p_amount_vnd bigint, p_proof_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.submit_rental_request(p_listing_id uuid, p_desired_start_on date, p_occupants smallint, p_idempotency_key uuid, p_desired_end_on date, p_note text)` | rentora_communication | - | yes | - |
| `api.submit_report(p_listing_id uuid, p_reason_code text, p_note text, p_evidence_asset_id uuid, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.submit_verification(p_property_id uuid, p_listing_id uuid, p_evidence_asset_id uuid, p_note text, p_idempotency_key uuid)` | rentora_publication | - | yes | - |
| `api.transfer_property(p_property_id uuid, p_phase text, p_transfer_id uuid, p_recipient_id uuid, p_previous_owner_mode text, p_previous_rooms boolean, p_previous_listings boolean, p_previous_finances boolean, p_expected_version bigint, p_idempotency_key uuid)` | rentora_property_command | - | yes | - |
| `api.transition_maintenance(p_ticket_id uuid, p_action text, p_text text, p_evidence_asset_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.update_property(p_property_id uuid, p_name text, p_area_code text, p_address_exact text, p_status text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_property_command | - | yes | - |
| `api.upsert_profile(p_display_name text, p_phone_e164 text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_identity_command | - | yes | - |
| `api.void_invoice(p_invoice_id uuid, p_reason text, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.withdraw_checkout(p_tenancy_id uuid, p_schedule_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_tenancy | - | yes | - |
| `api.withdraw_payment_claim(p_claim_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_finance | - | yes | - |
| `api.withdraw_rental_request(p_request_id uuid, p_expected_version bigint, p_idempotency_key uuid)` | rentora_communication | - | yes | - |
