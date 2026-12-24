package org.inaturalist.android;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import org.tinylog.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Helpers for handing things over to other apps (iNaturalist, browsers, etc.).
 */
public class OriginalAppUtils {
    private static final String TAG = "OriginalAppUtils";

    // Package of the original (unmodified) iNaturalist app. Written as a concatenation on purpose, so that a
    // project-wide search & replace of the package name doesn't change it to this mod's package.
    private static final String ORIGINAL_PACKAGE = "org.inaturalist" + ".android";

    /** Opens an observation page, letting the user pick which app opens it */
    public static void openObservationInOriginalApp(Context context, int observationId) {
        openLink(context, INaturalistService.HOST + "/observations/" + observationId);
    }

    /**
     * Opens a link. For web links, this always shows a list of all the apps that can open it (iNaturalist, browsers, etc.),
     * so the user can pick one. We show our own list instead of Android's chooser, because with a plain link intent
     * Android 12+ can skip the chooser and open the link straight in an app that is approved for the domain (which, in
     * this modded app, is the mod itself), and with a list of apps made by us it only shows the first three.
     */
    public static void openLink(Context context, String url) {
        Uri uri = Uri.parse(url.trim()).normalizeScheme();
        if (uri.getScheme() == null) {
            // e.g. "www.example.com"
            uri = Uri.parse("https://" + url.trim());
        }

        Intent viewIntent = new Intent(Intent.ACTION_VIEW, uri);

        if (!uri.getScheme().equals("http") && !uri.getScheme().equals("https")) {
            // Not a web link (e.g. an email address) - the list of browsers isn't relevant
            startActivity(context, viewIntent);
            return;
        }

        viewIntent.addCategory(Intent.CATEGORY_BROWSABLE);

        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> targets = new ArrayList<>();
        Set<String> seenPackages = new HashSet<>();

        // Apps that can open this specific link
        addTargets(pm, viewIntent, targets, seenPackages);

        // All browsers (any web link)
        Intent browserProbe = new Intent(Intent.ACTION_VIEW, Uri.parse("http://www.example.com"));
        browserProbe.addCategory(Intent.CATEGORY_BROWSABLE);
        addTargets(pm, browserProbe, targets, seenPackages);

        // Original iNaturalist app: for observation links, target its observation screen directly, in case
        // Android doesn't list it because it isn't approved for the link's domain
        if (url.startsWith(INaturalistService.HOST + "/observations/")) {
            Intent originalApp = new Intent(viewIntent);
            originalApp.setComponent(new ComponentName(ORIGINAL_PACKAGE, ORIGINAL_PACKAGE + ".ObservationViewerSlider"));
            addTargets(pm, originalApp, targets, seenPackages);
        }

        if (targets.isEmpty()) {
            Toast.makeText(context, R.string.original_inaturalist_not_installed, Toast.LENGTH_LONG).show();
            return;
        }

        showAppList(context, viewIntent, targets);
    }

    private static void showAppList(Context context, Intent viewIntent, List<ResolveInfo> targets) {
        PackageManager pm = context.getPackageManager();
        float density = context.getResources().getDisplayMetrics().density;
        int iconSize = Math.round(36 * density);
        int iconPadding = Math.round(16 * density);

        ArrayAdapter<ResolveInfo> adapter = new ArrayAdapter<ResolveInfo>(context, android.R.layout.simple_list_item_1, targets) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                ResolveInfo target = getItem(position);
                view.setText(target.activityInfo.applicationInfo.loadLabel(pm));
                Drawable icon = target.activityInfo.applicationInfo.loadIcon(pm);
                icon.setBounds(0, 0, iconSize, iconSize);
                view.setCompoundDrawablesRelative(icon, null, null, null);
                view.setCompoundDrawablePadding(iconPadding);
                return view;
            }
        };

        new AlertDialog.Builder(context)
                .setTitle(R.string.open_in_original_inaturalist)
                .setAdapter(adapter, (dialog, which) -> {
                    ActivityInfo app = targets.get(which).activityInfo;
                    Intent intent = new Intent(viewIntent);
                    intent.setComponent(new ComponentName(app.packageName, app.name));
                    // Launch the app in its own task, so it doesn't open on top of this app's task
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(context, intent);
                })
                .show();
    }

    private static void startActivity(Context context, Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Logger.tag(TAG).warn("No app can open the link: " + e);
            Toast.makeText(context, R.string.original_inaturalist_not_installed, Toast.LENGTH_LONG).show();
        }
    }

    private static void addTargets(PackageManager pm, Intent probe, List<ResolveInfo> targets, Set<String> seenPackages) {
        int flags = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) ? PackageManager.MATCH_ALL : 0;
        List<ResolveInfo> infos;
        try {
            infos = pm.queryIntentActivities(probe, flags);
        } catch (Exception e) {
            Logger.tag(TAG).warn("Failed querying activities: " + e);
            return;
        }

        for (ResolveInfo info : infos) {
            if ((info.activityInfo == null) || !info.activityInfo.exported) continue;
            if (seenPackages.add(info.activityInfo.packageName)) targets.add(info);
        }
    }
}
