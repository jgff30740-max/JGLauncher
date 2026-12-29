package net.kdt.pojavlaunch.fragments;

import static net.kdt.pojavlaunch.Tools.openPath;
import static net.kdt.pojavlaunch.Tools.shareLog;

import android.content.Intent;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.text.InputType;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.kdt.mcgui.mcVersionSpinner;

import net.kdt.pojavlaunch.CustomControlsActivity;
import net.kdt.pojavlaunch.CustomSkinManager;
import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import java.io.File;

public class MainMenuFragment extends Fragment {
    public static final String TAG = "MainMenuFragment";

    private mcVersionSpinner mVersionSpinner;
    private ActivityResultLauncher<String[]> mSkinImportLauncher;

    public MainMenuFragment(){
        super(R.layout.fragment_launcher);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mSkinImportLauncher = registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                this::importSelectedSkin);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        Button mNewsButton = view.findViewById(R.id.news_button);
        Button mDiscordButton = view.findViewById(R.id.discord_button);
        Button mCustomControlButton = view.findViewById(R.id.custom_control_button);
        Button mInstallJarButton = view.findViewById(R.id.install_jar_button);
        Button mShareLogsButton = view.findViewById(R.id.share_logs_button);
        Button mOpenDirectoryButton = view.findViewById(R.id.open_files_button);
        Button mCustomSkinButton = view.findViewById(R.id.custom_skin_button);

        ImageButton mEditProfileButton = view.findViewById(R.id.edit_profile_button);
        Button mPlayButton = view.findViewById(R.id.play_button);
        mVersionSpinner = view.findViewById(R.id.mc_version_spinner);

        mNewsButton.setOnClickListener(v -> Tools.openURL(requireActivity(), Tools.URL_HOME));
        mDiscordButton.setOnClickListener(v -> Tools.openURL(requireActivity(), getString(R.string.discord_invite)));
        mCustomControlButton.setOnClickListener(v -> startActivity(new Intent(requireContext(), CustomControlsActivity.class)));
        mInstallJarButton.setOnClickListener(v -> runInstallerWithConfirmation(false));
        mInstallJarButton.setOnLongClickListener(v->{
            runInstallerWithConfirmation(true);
            return true;
        });
        mEditProfileButton.setOnClickListener(v -> mVersionSpinner.openProfileEditor(requireActivity()));

        mPlayButton.setOnClickListener(v -> ExtraCore.setValue(ExtraConstants.LAUNCH_GAME, true));

        mShareLogsButton.setOnClickListener((v) -> shareLog(requireContext()));

        mOpenDirectoryButton.setOnClickListener((v)-> {
            Tools.switchDemo(Tools.isDemoProfile(v.getContext())); // avoid switching accounts being able to access
            if(Tools.isDemoProfile(v.getContext())){
                Toast.makeText(v.getContext(), R.string.toast_not_available_demo, Toast.LENGTH_LONG).show();
                return;
            }

            openPath(v.getContext(), getCurrentProfileDirectory(), false);
        });
        mCustomSkinButton.setOnClickListener(v -> showSkinManager());


        mNewsButton.setOnLongClickListener((v)->{
            Tools.swapFragment(requireActivity(), GamepadMapperFragment.class, GamepadMapperFragment.TAG, null);
            return true;
        });
    }

    private void showSkinManager() {
        MinecraftAccount account = PojavProfile.getCurrentProfileContent(requireContext(), null);
        if (account == null || !account.isLocal()) {
            Toast.makeText(requireContext(), R.string.skin_offline_required, Toast.LENGTH_LONG).show();
            return;
        }

        String[] actions = CustomSkinManager.hasSkin(account.username)
                ? new String[]{getString(R.string.skin_import_action), getString(R.string.skin_download_action),
                    getString(R.string.skin_remove_action)}
                : new String[]{getString(R.string.skin_import_action), getString(R.string.skin_download_action)};
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.skin_manage)
                .setMessage(R.string.skin_manager_note)
                .setItems(actions, (dialog, which) -> {
                    if (which == 0) {
                        mSkinImportLauncher.launch(new String[]{"image/png"});
                    } else if (which == 1) {
                        promptForSkinUrl(account.username);
                    } else {
                        try {
                            CustomSkinManager.removeSkin(account.username);
                            Toast.makeText(requireContext(), R.string.skin_removed, Toast.LENGTH_SHORT).show();
                        } catch (Exception e) {
                            Tools.showError(requireContext(), e);
                        }
                    }
                })
                .show();
    }

    private void promptForSkinUrl(String username) {
        EditText urlInput = new EditText(requireContext());
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setHint("https://...");
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.skin_download_action)
                .setMessage(R.string.skin_download_prompt)
                .setView(urlInput)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        downloadSkin(urlInput.getText().toString().trim(), username))
                .show();
    }

    private void importSelectedSkin(Uri uri) {
        if (uri == null || !isAdded()) return;
        MinecraftAccount account = PojavProfile.getCurrentProfileContent(requireContext(), null);
        if (account == null || !account.isLocal()) {
            Toast.makeText(requireContext(), R.string.skin_offline_required, Toast.LENGTH_LONG).show();
            return;
        }
        ContentResolver resolver = requireContext().getContentResolver();
        loadSkin(() -> CustomSkinManager.importSkin(resolver, uri, account.username));
    }

    private void downloadSkin(String url, String username) {
        loadSkin(() -> CustomSkinManager.downloadSkin(url, username));
    }

    private void loadSkin(SkinLoadTask task) {
        Context context = requireContext();
        Toast.makeText(context, R.string.global_waiting, Toast.LENGTH_SHORT).show();
        PojavApplication.sExecutorService.execute(() -> {
            Exception failure = null;
            try {
                task.run();
            } catch (Exception e) {
                failure = e;
            }
            Exception result = failure;
            android.app.Activity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    if (result == null) {
                        Toast.makeText(activity, R.string.skin_imported, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(activity,
                                getString(R.string.skin_import_error, result.getMessage()),
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private interface SkinLoadTask {
        void run() throws Exception;
    }

    private File getCurrentProfileDirectory() {
        String currentProfile = LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, null);
        if(!Tools.isValidString(currentProfile)) return new File(Tools.DIR_GAME_NEW);
        LauncherProfiles.load();
        MinecraftProfile profileObject = LauncherProfiles.mainProfileJson.profiles.get(currentProfile);
        if(profileObject == null) return new File(Tools.DIR_GAME_NEW);
        return Tools.getGameDirPath(profileObject);
    }

    @Override
    public void onResume() {
        super.onResume();
        mVersionSpinner.reloadProfiles();
    }

    private void runInstallerWithConfirmation(boolean isCustomArgs) {
        // avoid using custom installers to install a version
        if(Tools.isLocalProfile(requireContext()) || Tools.isDemoProfile(requireContext())){
            Toast.makeText(requireContext(), R.string.toast_not_available_demo, Toast.LENGTH_LONG).show();
            return;
        }

        if (ProgressKeeper.getTaskCount() == 0)
            Tools.installMod(requireActivity(), isCustomArgs);
        else
            Toast.makeText(requireContext(), R.string.tasks_ongoing, Toast.LENGTH_LONG).show();
    }
}
