package com.test.feature.profile.data;

import com.test.core.server.ServerConnector;
import java.io.IOException;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

import android.app.Activity;
import android.content.Context;
import android.widget.Toast;

import com.test.core.server.ServerConnector;
import java.io.IOException;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ProfileCallback implements Callback<ServerConnector.ResponseMessage> {
    private final Context context;
    private final OnSuccess onSuccess;

    public interface OnSuccess {
        void onSuccess(ServerConnector.ResponseMessage body);
    }

    public ProfileCallback(Context context, OnSuccess onSuccess) {
        this.context = context;
        this.onSuccess = onSuccess;
    }

    @Override
    public void onResponse(Call<ServerConnector.ResponseMessage> call, Response<ServerConnector.ResponseMessage> response) {
        if (response.isSuccessful() && response.body() != null) {
            onSuccess.onSuccess(response.body());
        } else {
            String errorMessage = "Неизвестная ошибка";
            try {
                if (response.errorBody() != null) {
                    errorMessage = response.errorBody().string();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
            String finalErrorMessage = errorMessage;
            // ВАЖНО: проверяем, что контекст - это Activity, чтобы не упасть
            if (context instanceof Activity) {
                ((Activity) context).runOnUiThread(() ->
                        Toast.makeText(context, "Ошибка сервера (код " + response.code() + "): " + finalErrorMessage, Toast.LENGTH_LONG).show()
                );
            }
        }
    }

    @Override
    public void onFailure(Call<ServerConnector.ResponseMessage> call, Throwable t) {
        if (context instanceof Activity) {
            ((Activity) context).runOnUiThread(() ->
                    Toast.makeText(context, "Ошибка клиента: " + t.getMessage(), Toast.LENGTH_SHORT).show()
            );
        }
    }
}