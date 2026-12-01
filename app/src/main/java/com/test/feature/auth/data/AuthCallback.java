package com.test.feature.auth.data;

import com.test.core.server.ServerConnector;
import java.io.IOException;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import android.content.Context;
import android.widget.Toast;
public class AuthCallback implements Callback<ServerConnector.ResponseMessage>{
    private final Context context;
    private final OnAuthSuccessListener listener;
    public interface OnAuthSuccessListener {
        void onSuccess(ServerConnector.ResponseMessage body);
    }

    public AuthCallback(Context context, OnAuthSuccessListener listener) {
        this.context = context;
        this.listener = listener;
    }
    @Override
    public void onResponse(Call<ServerConnector.ResponseMessage> call,
                           Response<ServerConnector.ResponseMessage> response) {
        if (response.isSuccessful() && response.body() != null) {
            listener.onSuccess(response.body());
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
            ((android.app.Activity) context).runOnUiThread(() ->
                    Toast.makeText(context,
                            "Ошибка сервера (код " + response.code() + "): " + finalErrorMessage,
                            Toast.LENGTH_LONG).show()
            );
        }
    }

    @Override
    public void onFailure(Call<ServerConnector.ResponseMessage> call, Throwable t) {
        Toast.makeText(context, "Ошибка клиента: " + t.getMessage(), Toast.LENGTH_SHORT).show();
    }
}
