# Sistema distribuido de inventario de supermercados

Proyecto integrador de Sistemas Distribuidos (UNL). Microservicios con Spring Boot, RabbitMQ, PostgreSQL y Docker Compose.

## Algoritmos implementados
- Sincronización de relojes: Lamport, Cristian, Berkeley
- Exclusión mutua: servidor centralizado, Ricart y Agrawala, Anillo de Token
- Elección de coordinador: Bully, Anillo
- Consenso: generales bizantinos OM(1)

## Estructura
| Carpeta | Contenido |
|---|---|
| api-gateway | Entrada única (Spring Cloud Gateway) |
| ms-catalogo | Productos y SKU |
| ms-inventario | Stock por sucursal y producto, Outbox |
| ms-ventas | Solicitudes y confirmaciones idempotentes |
| nodo-coordinacion | Nodos N1 a N4 con los algoritmos |
| frontend | Panel de monitoreo (React y Web STOMP), http://localhost:3000 |
| pruebas | Pruebas de concurrencia y fallos |
| docs | Documento técnico y diagramas |

## Integrantes
- Alexander Sánchez
- María Chuico
- Mateo Rojas
- Cristhian Valverde 

alexander come pan tieso
