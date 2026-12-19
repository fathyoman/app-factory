package com.builder.htmlapp;

import android.content.Context;

import com.builder.htmlapp.engine.ModelDownloadController;

/** `/model` command glue. Only the owner's command starts a download. */
final class NovaModel {
    private NovaModel() {}

    static String handle(Context ctx, String arg) {
        return ModelDownloadController.command(ctx, arg);
    }
}
