package art.arcane.iris.localization;

import art.arcane.volmlib.util.localization.LinesKey;
import art.arcane.volmlib.util.localization.MessageKey;
import art.arcane.volmlib.util.localization.PluralKey;
import art.arcane.volmlib.util.localization.TextKey;

import java.util.List;
import java.util.Map;

public final class BukkitRuntimeMessages {
    public static final TextKey COMMAND_PACK_PACKS_FOLDER_NOT_FOUND = TextKey.of(
            "iris.bukkit.runtime.commandpack.packs_folder_not_found",
            C.RED + "packs/ folder not found."
    );
    public static final TextKey COMMAND_PACK_NO_PACKS_VALIDATE = TextKey.of(
            "iris.bukkit.runtime.commandpack.no_packs_validate",
            C.YELLOW + "No packs to validate."
    );
    public static final TextKey COMMAND_PACK_VALIDATION_COMPLETE_BROKEN_PACKS = TextKey.of(
            "iris.bukkit.runtime.commandpack.validation_complete_broken_packs",
            C.GREEN + "Validation complete. Broken packs: " + "{broken}" + "/" + "{value}"
    );
    public static final TextKey COMMAND_PACK_PACK_NOT_FOUND_UNDER_PACKS = TextKey.of(
            "iris.bukkit.runtime.commandpack.pack_not_found_under_packs",
            C.RED + "Pack '" + "{pack}" + "' not found under packs/."
    );
    public static final TextKey COMMAND_PACK_NO_CLEANUP_CANDIDATES_FOUND_PACK = TextKey.of(
            "iris.bukkit.runtime.commandpack.no_cleanup_candidates_found_pack",
            C.GREEN + "No cleanup candidates found for pack '" + "{pack}" + "'."
    );
    public static final TextKey COMMAND_PACK_QUARANTINED_CLEANUP_CANDIDATE_S_UNDER = TextKey.of(
            "iris.bukkit.runtime.commandpack.quarantined_cleanup_candidate_s_under",
            C.GREEN + "Quarantined " + "{size}" + " cleanup candidate(s) under " + "{quarantinePath}" + "."
    );
    public static final TextKey COMMAND_PACK_CLEANUP_MODE_MUST_BE_PREVIEW_APPLY = TextKey.of(
            "iris.bukkit.runtime.commandpack.cleanup_mode_must_be_preview_apply",
            C.RED + "Cleanup mode must be preview or apply."
    );
    public static final TextKey COMMAND_PACK_NO_CLEANUP_CANDIDATES_FOUND_PACK_2 = TextKey.of(
            "iris.bukkit.runtime.commandpack.no_cleanup_candidates_found_pack_2",
            C.GREEN + "No cleanup candidates found for pack '" + "{pack}" + "'."
    );
    public static final TextKey COMMAND_PACK_CLEANUP_PREVIEW_PACK_CANDIDATE_S_NO_FILES_WERE_CHANGED = TextKey.of(
            "iris.bukkit.runtime.commandpack.cleanup_preview_pack_candidate_s_no_files_were_changed",
            C.YELLOW + "Cleanup preview for pack '" + "{pack}" + "': " + "{size}" + " candidate(s). No files were changed."
    );
    public static final TextKey COMMAND_PACK_RUN_IRIS_PACK_CLEANUP_MODE_APPLY_QUARANTINE_THESE_CANDIDATES_AFTER_FRESH_SCAN = TextKey.of(
            "iris.bukkit.runtime.commandpack.run_iris_pack_cleanup_mode_apply_quarantine_these_candidates_after_fresh_scan",
            C.GRAY + "Run /iris pack cleanup " + "{pack}" + " mode=apply to quarantine these candidates after a fresh scan."
    );
    public static final TextKey COMMAND_PACK_RESTORE_REFUSED_BECAUSE_DESTINATION_S_ALREADY_EXIST = TextKey.of(
            "iris.bukkit.runtime.commandpack.restore_refused_because_destination_s_already_exist",
            C.RED + "Restore refused because " + "{size}" + " destination(s) already exist."
    );
    public static final TextKey COMMAND_PACK_NOTHING_RESTORE_PACK = TextKey.of(
            "iris.bukkit.runtime.commandpack.nothing_restore_pack",
            C.YELLOW + "Nothing to restore for pack '" + "{pack}" + "'."
    );
    public static final TextKey COMMAND_PACK_RESTORED_FILE_S_FROM = TextKey.of(
            "iris.bukkit.runtime.commandpack.restored_file_s_from",
            C.GREEN + "Restored " + "{size}" + " file(s) from " + "{dumpPath}" + "."
    );
    public static final TextKey COMMAND_PACK_RESTORE_MODE_MUST_BE_PREVIEW_APPLY = TextKey.of(
            "iris.bukkit.runtime.commandpack.restore_mode_must_be_preview_apply",
            C.RED + "Restore mode must be preview or apply."
    );
    public static final TextKey COMMAND_PACK_NOTHING_RESTORE_PACK_2 = TextKey.of(
            "iris.bukkit.runtime.commandpack.nothing_restore_pack_2",
            C.YELLOW + "Nothing to restore for pack '" + "{pack}" + "'."
    );
    public static final TextKey COMMAND_PACK_RESTORE_PREVIEW_FILE_S_NO_FILES_WERE_CHANGED = TextKey.of(
            "iris.bukkit.runtime.commandpack.restore_preview_file_s_no_files_were_changed",
            C.YELLOW + "Restore preview for " + "{dumpPath}" + ": " + "{size}" + " file(s). No files were changed."
    );
    public static final TextKey COMMAND_PACK_RESTORE_IS_BLOCKED_BY_EXISTING_DESTINATION_S = TextKey.of(
            "iris.bukkit.runtime.commandpack.restore_is_blocked_by_existing_destination_s",
            C.RED + "Restore is blocked by " + "{size}" + " existing destination(s)."
    );
    public static final TextKey COMMAND_PACK_RUN_IRIS_PACK_RESTORE_MODE_APPLY_RESTORE_AFTER_FRESH_CONFLICT_CHECK = TextKey.of(
            "iris.bukkit.runtime.commandpack.run_iris_pack_restore_mode_apply_restore_after_fresh_conflict_check",
            C.GRAY + "Run /iris pack restore " + "{pack}" + " mode=apply to restore after a fresh conflict check."
    );
    public static final TextKey COMMAND_PACK_NO_VALIDATION_RESULTS_RECORDED_RUN_IRIS_PACK_VALIDATE_FIRST = TextKey.of(
            "iris.bukkit.runtime.commandpack.no_validation_results_recorded_run_iris_pack_validate_first",
            C.YELLOW + "No validation results recorded. Run /iris pack validate first."
    );
    public static final TextKey COMMAND_PACK_STATUS_OK = TextKey.of(
            "iris.bukkit.runtime.commandpack.status.ok",
            C.GREEN + "OK" + C.RESET + " {pack}" + C.GRAY + " (blocking={blocking}, warnings={warnings})"
    );
    public static final TextKey COMMAND_PACK_STATUS_BROKEN = TextKey.of(
            "iris.bukkit.runtime.commandpack.status.broken",
            C.RED + "BROKEN" + C.RESET + " {pack}" + C.GRAY + " (blocking={blocking}, warnings={warnings})"
    );
    public static final TextKey COMMAND_PACK_CLEANUP_FAILED = TextKey.of(
            "iris.bukkit.runtime.commandpack.cleanup_failed",
            C.RED + "Cleanup failed: {error}"
    );
    public static final TextKey COMMAND_PACK_RESTORE_FAILED = TextKey.of(
            "iris.bukkit.runtime.commandpack.restore_failed",
            C.RED + "Restore failed: {error}"
    );
    public static final TextKey COMMAND_PACK_PATH_STILL_QUARANTINED = TextKey.of(
            "iris.bukkit.runtime.commandpack.path.still_quarantined",
            "still quarantined"
    );
    public static final TextKey COMMAND_PACK_PATH_QUARANTINED = TextKey.of(
            "iris.bukkit.runtime.commandpack.path.quarantined",
            "quarantined"
    );
    public static final TextKey COMMAND_PACK_PATH_CANDIDATE = TextKey.of(
            "iris.bukkit.runtime.commandpack.path.candidate",
            "candidate"
    );
    public static final TextKey COMMAND_PACK_PATH_CONFLICT = TextKey.of(
            "iris.bukkit.runtime.commandpack.path.conflict",
            "conflict"
    );
    public static final TextKey COMMAND_PACK_PATH_RESTORED = TextKey.of(
            "iris.bukkit.runtime.commandpack.path.restored",
            "restored"
    );
    public static final TextKey COMMAND_PACK_PATH_FILE = TextKey.of(
            "iris.bukkit.runtime.commandpack.path.file",
            "file"
    );
    public static final TextKey COMMAND_PACK_NO_VALIDATION_RESULT_RUN_IRIS_PACK_VALIDATE = TextKey.of(
            "iris.bukkit.runtime.commandpack.no_validation_result_run_iris_pack_validate",
            C.YELLOW + "No validation result for '" + "{pack}" + "'. Run /iris pack validate pack=" + "{pack2}" + "."
    );
    public static final TextKey COMMAND_PACK_PACK_IS_LOADABLE_WARNINGS = TextKey.of(
            "iris.bukkit.runtime.commandpack.pack_is_loadable_warnings",
            C.GREEN + "Pack '" + "{packName}" + "' is loadable." + C.GRAY + " (warnings=" + "{size}" + ")"
    );
    public static final TextKey COMMAND_PACK_PACK_IS_BROKEN = TextKey.of(
            "iris.bukkit.runtime.commandpack.pack_is_broken",
            C.RED + "Pack '" + "{packName}" + "' is BROKEN:"
    );
    public static final TextKey COMMAND_PACK_MESSAGE = TextKey.of(
            "iris.bukkit.runtime.commandpack.message",
            C.RED + "  - " + "{reason}"
    );
    public static final TextKey COMMAND_PACK_MESSAGE_2 = TextKey.of(
            "iris.bukkit.runtime.commandpack.message_2",
            C.YELLOW + "  ! " + "{value}"
    );
    public static final PluralKey COMMAND_PACK_MORE_WARNING_S = PluralKey.of(
            "iris.bukkit.runtime.commandpack.more_warning_s",
            "count",
            Map.of(
                    "one", C.GRAY + "  ... and {count} more warning.",
                    "other", C.GRAY + "  ... and {count} more warnings."
            )
    );
    public static final TextKey COMMAND_PACK_COMPAT_HEADER = TextKey.of(
            "iris.bukkit.runtime.commandpack.compat_header",
            C.YELLOW + "Pack '" + "{pack}" + "': content unavailable on Minecraft " + "{version}"
    );
    public static final TextKey COMMAND_PACK_COMPAT_NONE = TextKey.of(
            "iris.bukkit.runtime.commandpack.compat_none",
            C.GREEN + "Pack '" + "{pack}" + "' uses no content that is unavailable on Minecraft " + "{version}" + "."
    );
    public static final TextKey COMMAND_PACK_COMPAT_REMEDY = TextKey.of(
            "iris.bukkit.runtime.commandpack.compat_remedy",
            C.GRAY + "Update the server to a newer Minecraft to restore this content, or declare fallbacks"
                    + " (dimension blockFallbacks, block backup)."
    );
    public static final LinesKey COMMAND_DEVELOPER_UPDATE_WORLD_WARNING = LinesKey.of(
            "iris.bukkit.runtime.commanddeveloper.stage_world_generation_update_warning",
            C.RED + "Back up the complete world before staging this update.",
            C.YELLOW + "Existing chunks will not be regenerated or rewritten.",
            C.YELLOW + "New chunks use the staged pack after restart and blend across the frozen boundary.",
            C.YELLOW + "The world seed, height, environment, and dimension type cannot change.",
            C.YELLOW + "Every backup must retain the complete iris/generation directory.",
            C.RED + "To stage the update and request a clean restart:",
            C.RED + "/iris developer update-world {world} {pack} confirm=true"
    );
    public static final TextKey COMMAND_PACK_UPDATE_WORLD_REQUIRES_PERSISTENT_WORLD = TextKey.of(
            "iris.bukkit.runtime.commandpack.update_world_requires_persistent_world",
            C.RED + "Choose a loaded Iris world. Studio worlds cannot receive generation updates."
    );
    public static final TextKey COMMAND_PACK_UPDATE_WORLD_STAGED = TextKey.of(
            "iris.bukkit.runtime.commandpack.update_world_staged",
            C.GREEN + "Staged {pack} v{version} for world '{world}'. A clean restart will activate the pack with terrain blending."
    );
    public static final TextKey COMMAND_PACK_UPDATE_WORLD_UNCHANGED = TextKey.of(
            "iris.bukkit.runtime.commandpack.update_world_unchanged",
            C.GREEN + "World '{world}' already uses {pack} v{version} with the same generation settings. No restart is needed."
    );
    public static final TextKey IRIS_CONVERTER_NO_SCHEMATIC_FILES_CONVERT_FOUND = TextKey.of(
            "iris.bukkit.runtime.irisconverter.no_schematic_files_convert_found",
            "No schematic files to convert found in " + "{path}"
    );
    public static final TextKey IRIS_CONVERTER_CONVERTED = TextKey.of(
            "iris.bukkit.runtime.irisconverter.converted",
            C.IRIS + "Converted " + "{name}" + " -> " + "{value}" + " in " + "{value2}"
    );
    public static final TextKey IRIS_CONVERTER_CONVERTED_2 = TextKey.of(
            "iris.bukkit.runtime.irisconverter.converted_2",
            C.IRIS + "Converted " + "{name}" + " -> " + "{value}"
    );
    public static final TextKey IRIS_CONVERTER_FAILED_SAVE = TextKey.of(
            "iris.bukkit.runtime.irisconverter.failed_save",
            C.RED + "Failed to save: " + "{name}"
    );
    public static final TextKey IRIS_CONVERTER_FAILED_CONVERT = TextKey.of(
            "iris.bukkit.runtime.irisconverter.failed_convert",
            C.RED + "Failed to convert: " + "{name}"
    );
    public static final TextKey IRIS_CONVERTER_CONVERTED_3 = TextKey.of(
            "iris.bukkit.runtime.irisconverter.converted_3",
            C.GRAY + "Converted: " + "{get}" + " in " + "{value}"
    );
    public static final TextKey IRIS_CONVERTER_SOME_SCHEMATICS_FAILED_CONVERT_CHECK_CONSOLE_DETAILS = TextKey.of(
            "iris.bukkit.runtime.irisconverter.some_schematics_failed_convert_check_console_details",
            C.RED + "Some schematics failed to convert. Check the console for details."
    );
    public static final TextKey STUDIO_S_V_C_PACK_COPY_REQUIRES_ASYNC_THREAD = TextKey.of(
            "iris.bukkit.runtime.studiosvc.pack_copy_requires_async_thread",
            C.RED + "Iris refused to copy the world pack on the Bukkit primary thread."
    );
    public static final TextKey STUDIO_S_V_C_PACK_INSTALL_FAILED = TextKey.of(
            "iris.bukkit.runtime.studiosvc.pack_install_failed",
            C.RED + "Failed to install world pack " + C.WHITE + "{dimension}" + C.RED + ": {error}"
    );
    public static final TextKey STUDIO_S_V_C_LOOKING_PACKAGE = TextKey.of(
            "iris.bukkit.runtime.studiosvc.looking_package",
            "Looking for Package: " + "{type}"
    );
    public static final TextKey STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD = TextKey.of(
            "iris.bukkit.runtime.studiosvc.failed_open_studio_world",
            "Failed to open studio world: " + "{error}"
    );
    public static final TextKey STUDIO_S_V_C_CANNOT_OPEN_STUDIO_PACK_HAS_BLOCKING_ERRORS = TextKey.of(
            "iris.bukkit.runtime.studiosvc.cannot_open_studio_pack_has_blocking_errors",
            "Cannot open studio '" + "{dimm}" + "' - pack has blocking errors:"
    );
    public static final TextKey STUDIO_S_V_C_MESSAGE = TextKey.of(
            "iris.bukkit.runtime.studiosvc.message",
            " - " + "{reason}"
    );
    public static final TextKey STUDIO_S_V_C_FIX_PACK_RUN_IRIS_PACK_VALIDATE_REVALIDATE = TextKey.of(
            "iris.bukkit.runtime.studiosvc.fix_pack_run_iris_pack_validate_revalidate",
            "Fix the pack and run /iris pack validate pack=" + "{dimm}" + " to revalidate."
    );
    public static final TextKey STUDIO_S_V_C_FAILED_CLOSE_EXISTING_STUDIO_PROJECT = TextKey.of(
            "iris.bukkit.runtime.studiosvc.failed_close_existing_studio_project",
            "Failed to close the existing studio project: " + "{error}"
    );
    public static final TextKey STUDIO_S_V_C_FAILED_CLOSE_EXISTING_STUDIO_PROJECT_2 = TextKey.of(
            "iris.bukkit.runtime.studiosvc.failed_close_existing_studio_project_2",
            "Failed to close the existing studio project: " + "{error}"
    );
    public static final TextKey STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD_2 = TextKey.of(
            "iris.bukkit.runtime.studiosvc.failed_open_studio_world_2",
            "Failed to open studio world: " + "{error}"
    );
    public static final TextKey STUDIO_S_V_C_COULDN_T_FIND_PACK_CREATE_NEW_DIMENSION_FROM = TextKey.of(
            "iris.bukkit.runtime.studiosvc.couldn_t_find_pack_create_new_dimension_from",
            "Couldn't find the pack to create a new dimension from."
    );
    public static final TextKey STUDIO_S_V_C_MISSING_IMPORTED_DIMENSION_FILE = TextKey.of(
            "iris.bukkit.runtime.studiosvc.missing_imported_dimension_file",
            "Missing Imported Dimension File"
    );
    public static final TextKey STUDIO_S_V_C_IMPORTING_INTO_NEW_PROJECT = TextKey.of(
            "iris.bukkit.runtime.studiosvc.importing_into_new_project",
            "Importing " + "{downloadable}" + " into new Project " + "{s}"
    );
    public static final TextKey IRIS_PROJECT_STUDIO_OPEN_FAILED = TextKey.of(
            "iris.bukkit.runtime.irisproject.studio_open_failed",
            C.RED + "Studio open failed: " + "{error}"
    );
    public static final TextKey IRIS_PROJECT_STUDIO_OPEN_FAILED_2 = TextKey.of(
            "iris.bukkit.runtime.irisproject.studio_open_failed_2",
            C.RED + "Studio open failed."
    );
    public static final TextKey IRIS_PROJECT_STUDIO_READY = TextKey.of(
            "iris.bukkit.runtime.irisproject.studio_ready",
            C.GREEN + "Studio ready " + C.GRAY + "(" + "{value}" + ")"
    );
    public static final TextKey IRIS_ENGINE_TOTAL = TextKey.of(
            "iris.bukkit.runtime.irisengine.total",
            "Total: " + C.BOLD + C.WHITE + "{value}"
    );
    public static final TextKey IRIS_ENGINE_ENGINE = TextKey.of(
            "iris.bukkit.runtime.irisengine.engine",
            "  Engine " + C.UNDERLINE + C.GREEN + "{i}" + C.RESET + ": " + C.BOLD + C.WHITE + "{value}"
    );
    public static final TextKey IRIS_ENGINE_DETAILS = TextKey.of(
            "iris.bukkit.runtime.irisengine.details",
            "Details: "
    );
    public static final TextKey IRIS_ENGINE_MESSAGE = TextKey.of(
            "iris.bukkit.runtime.irisengine.message",
            "  " + "{befb}" + "{num}" + "{afb}" + ": " + C.BOLD + C.WHITE + "{value}"
    );
    public static final TextKey ENGINE_BUKKIT_OPS_IS_NOT_DEFINED_DIMENSION = TextKey.of(
            "iris.bukkit.runtime.enginebukkitops.is_not_defined_dimension",
            C.RED + "{name}" + " is not defined in the dimension!"
    );
    public static final TextKey ENGINE_BUKKIT_OPS_COULD_NOT_FIND_WITHIN_SEARCH_RANGE = TextKey.of(
            "iris.bukkit.runtime.enginebukkitops.could_not_find_within_search_range",
            C.RED + "Could not find " + "{message}" + " within search range."
    );
    public static final TextKey ENGINE_BUKKIT_OPS_TELEPORTING = TextKey.of(
            "iris.bukkit.runtime.enginebukkitops.teleporting",
            C.GREEN + "Teleporting to " + "{message}" + "..."
    );
    public static final TextKey ENGINE_BUKKIT_OPS_AT = TextKey.of(
            "iris.bukkit.runtime.enginebukkitops.at",
            C.GREEN + "{message}" + " at: " + "{blockX}" + " " + "{blockY}" + " " + "{blockZ}"
    );
    public static final TextKey IRIS_TOOLBELT_YOU_HAVE_BEEN_EVACUATED_FROM_THIS_WORLD = TextKey.of(
            "iris.bukkit.runtime.iristoolbelt.you_have_been_evacuated_from_this_world",
            "You have been evacuated from this world."
    );
    public static final TextKey IRIS_TOOLBELT_YOU_HAVE_BEEN_EVACUATED_FROM_THIS_WORLD_2 = TextKey.of(
            "iris.bukkit.runtime.iristoolbelt.you_have_been_evacuated_from_this_world_2",
            "You have been evacuated from this world. " + "{m}"
    );
    public static final TextKey SERVER_CONFIGURATOR_THERE_ARE_SOME_IRIS_PACKS_THAT_HAVE_CUSTOM_BIOMES_THEM = TextKey.of(
            "iris.bukkit.runtime.serverconfigurator.there_are_some_iris_packs_that_have_custom_biomes_them",
            "There are some Iris Packs that have custom biomes in them"
    );
    public static final TextKey SERVER_CONFIGURATOR_YOU_NEED_RESTART_YOUR_SERVER_USE_THESE_PACKS = TextKey.of(
            "iris.bukkit.runtime.serverconfigurator.you_need_restart_your_server_use_these_packs",
            "You need to restart your server to use these packs."
    );

    private static final List<MessageKey> KEYS = List.of(
            COMMAND_PACK_PACKS_FOLDER_NOT_FOUND,
            COMMAND_PACK_NO_PACKS_VALIDATE,
            COMMAND_PACK_VALIDATION_COMPLETE_BROKEN_PACKS,
            COMMAND_PACK_PACK_NOT_FOUND_UNDER_PACKS,
            COMMAND_PACK_NO_CLEANUP_CANDIDATES_FOUND_PACK,
            COMMAND_PACK_QUARANTINED_CLEANUP_CANDIDATE_S_UNDER,
            COMMAND_PACK_CLEANUP_MODE_MUST_BE_PREVIEW_APPLY,
            COMMAND_PACK_NO_CLEANUP_CANDIDATES_FOUND_PACK_2,
            COMMAND_PACK_CLEANUP_PREVIEW_PACK_CANDIDATE_S_NO_FILES_WERE_CHANGED,
            COMMAND_PACK_RUN_IRIS_PACK_CLEANUP_MODE_APPLY_QUARANTINE_THESE_CANDIDATES_AFTER_FRESH_SCAN,
            COMMAND_PACK_RESTORE_REFUSED_BECAUSE_DESTINATION_S_ALREADY_EXIST,
            COMMAND_PACK_NOTHING_RESTORE_PACK,
            COMMAND_PACK_RESTORED_FILE_S_FROM,
            COMMAND_PACK_RESTORE_MODE_MUST_BE_PREVIEW_APPLY,
            COMMAND_PACK_NOTHING_RESTORE_PACK_2,
            COMMAND_PACK_RESTORE_PREVIEW_FILE_S_NO_FILES_WERE_CHANGED,
            COMMAND_PACK_RESTORE_IS_BLOCKED_BY_EXISTING_DESTINATION_S,
            COMMAND_PACK_RUN_IRIS_PACK_RESTORE_MODE_APPLY_RESTORE_AFTER_FRESH_CONFLICT_CHECK,
            COMMAND_PACK_NO_VALIDATION_RESULTS_RECORDED_RUN_IRIS_PACK_VALIDATE_FIRST,
            COMMAND_PACK_STATUS_OK,
            COMMAND_PACK_STATUS_BROKEN,
            COMMAND_PACK_CLEANUP_FAILED,
            COMMAND_PACK_RESTORE_FAILED,
            COMMAND_PACK_PATH_STILL_QUARANTINED,
            COMMAND_PACK_PATH_QUARANTINED,
            COMMAND_PACK_PATH_CANDIDATE,
            COMMAND_PACK_PATH_CONFLICT,
            COMMAND_PACK_PATH_RESTORED,
            COMMAND_PACK_PATH_FILE,
            COMMAND_PACK_NO_VALIDATION_RESULT_RUN_IRIS_PACK_VALIDATE,
            COMMAND_PACK_PACK_IS_LOADABLE_WARNINGS,
            COMMAND_PACK_PACK_IS_BROKEN,
            COMMAND_PACK_MESSAGE,
            COMMAND_PACK_MESSAGE_2,
            COMMAND_PACK_MORE_WARNING_S,
            COMMAND_PACK_COMPAT_HEADER,
            COMMAND_PACK_COMPAT_NONE,
            COMMAND_PACK_COMPAT_REMEDY,
            COMMAND_DEVELOPER_UPDATE_WORLD_WARNING,
            COMMAND_PACK_UPDATE_WORLD_REQUIRES_PERSISTENT_WORLD,
            COMMAND_PACK_UPDATE_WORLD_STAGED,
            COMMAND_PACK_UPDATE_WORLD_UNCHANGED,
            IRIS_CONVERTER_NO_SCHEMATIC_FILES_CONVERT_FOUND,
            IRIS_CONVERTER_CONVERTED,
            IRIS_CONVERTER_CONVERTED_2,
            IRIS_CONVERTER_FAILED_SAVE,
            IRIS_CONVERTER_FAILED_CONVERT,
            IRIS_CONVERTER_CONVERTED_3,
            IRIS_CONVERTER_SOME_SCHEMATICS_FAILED_CONVERT_CHECK_CONSOLE_DETAILS,
            STUDIO_S_V_C_PACK_COPY_REQUIRES_ASYNC_THREAD,
            STUDIO_S_V_C_PACK_INSTALL_FAILED,
            STUDIO_S_V_C_LOOKING_PACKAGE,
            STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD,
            STUDIO_S_V_C_CANNOT_OPEN_STUDIO_PACK_HAS_BLOCKING_ERRORS,
            STUDIO_S_V_C_MESSAGE,
            STUDIO_S_V_C_FIX_PACK_RUN_IRIS_PACK_VALIDATE_REVALIDATE,
            STUDIO_S_V_C_FAILED_CLOSE_EXISTING_STUDIO_PROJECT,
            STUDIO_S_V_C_FAILED_CLOSE_EXISTING_STUDIO_PROJECT_2,
            STUDIO_S_V_C_FAILED_OPEN_STUDIO_WORLD_2,
            STUDIO_S_V_C_COULDN_T_FIND_PACK_CREATE_NEW_DIMENSION_FROM,
            STUDIO_S_V_C_MISSING_IMPORTED_DIMENSION_FILE,
            STUDIO_S_V_C_IMPORTING_INTO_NEW_PROJECT,
            IRIS_PROJECT_STUDIO_OPEN_FAILED,
            IRIS_PROJECT_STUDIO_OPEN_FAILED_2,
            IRIS_PROJECT_STUDIO_READY,
            IRIS_ENGINE_TOTAL,
            IRIS_ENGINE_ENGINE,
            IRIS_ENGINE_DETAILS,
            IRIS_ENGINE_MESSAGE,
            ENGINE_BUKKIT_OPS_IS_NOT_DEFINED_DIMENSION,
            ENGINE_BUKKIT_OPS_COULD_NOT_FIND_WITHIN_SEARCH_RANGE,
            ENGINE_BUKKIT_OPS_TELEPORTING,
            ENGINE_BUKKIT_OPS_AT,
            IRIS_TOOLBELT_YOU_HAVE_BEEN_EVACUATED_FROM_THIS_WORLD,
            IRIS_TOOLBELT_YOU_HAVE_BEEN_EVACUATED_FROM_THIS_WORLD_2,
            SERVER_CONFIGURATOR_THERE_ARE_SOME_IRIS_PACKS_THAT_HAVE_CUSTOM_BIOMES_THEM,
            SERVER_CONFIGURATOR_YOU_NEED_RESTART_YOUR_SERVER_USE_THESE_PACKS
    );

    private BukkitRuntimeMessages() {
    }

    public static List<MessageKey> keys() {
        return KEYS;
    }
}
