package com.karyakina.dto;

/** Тело запроса для действий с обязательной причиной (день 54 — отказ от заявки через API). */
public class ReasonRequest {

    private String reason;

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }
}
