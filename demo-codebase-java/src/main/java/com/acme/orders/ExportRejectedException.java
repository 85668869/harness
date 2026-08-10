package com.acme.orders;

/** 结果超过硬上限，拒绝导出。 */
public class ExportRejectedException extends RuntimeException {
    public ExportRejectedException(String message) {
        super(message);
    }
}
