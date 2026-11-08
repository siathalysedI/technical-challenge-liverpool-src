package com.liverpool.pedidos.pedido.domain;

/**
 * Canal de origen del pedido. Un canal nuevo es un adaptador, no un cambio de
 * esquema (así lo declara el contrato).
 */
public enum Canal {
    APP,
    WEB
}
