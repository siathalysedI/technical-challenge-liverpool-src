package com.liverpool.pedidos.pedido.application;

/**
 * Petición de página con la cota del contrato: página desde cero, tamaño entre 1 y
 * 100. El borde REST valida antes, pero el puerto no confía en quien lo llama.
 */
public record Pagina(int indice, int tamano) {

    public Pagina {
        if (indice < 0) {
            throw new IllegalArgumentException("el índice de página no puede ser negativo: " + indice);
        }
        if (tamano < 1 || tamano > 100) {
            throw new IllegalArgumentException("el tamaño de página debe estar entre 1 y 100: " + tamano);
        }
    }
}
