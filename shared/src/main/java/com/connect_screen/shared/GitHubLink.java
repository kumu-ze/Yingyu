package com.connect_screen.shared;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;

public final class GitHubLink {
    private static final Uri PROFILE = Uri.parse("https://github.com/kumu-ze");

    private GitHubLink() {}

    public static void open(View button) {
        try {
            button.getContext().startActivity(new Intent(Intent.ACTION_VIEW, PROFILE));
        } catch (ActivityNotFoundException unavailable) {
            Toast.makeText(button.getContext(), PROFILE.toString(), Toast.LENGTH_LONG).show();
        }
    }
}
