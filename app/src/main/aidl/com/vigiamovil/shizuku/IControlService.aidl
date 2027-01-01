package com.vigiamovil.shizuku;

// Lo que Vigía puede pedir con permisos de consola. No hay forma de mandar una orden libre.
// Las órdenes devuelven null si salieron bien y, si no, lo que respondió el teléfono.
interface IControlService {
    // Código fijado por Shizuku para cerrar el servicio.
    void destroy() = 16777114;

    String forceStop(String packageName) = 1;
    String revoke(String packageName, String permission) = 2;
    String restrict(String packageName, boolean restricted) = 3;
    String readRestriction(String packageName) = 4;
    String grantSelf(String packageName, String permission) = 5;
    String sockets() = 6;
    String cpuSample() = 7;
}
