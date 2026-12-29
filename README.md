# Inventario distribuido de supermercados

Proyecto integrador de Sistemas Distribuidos (UNL), implementado con Java 17,
Spring Boot, RabbitMQ, PostgreSQL, H2, React y Docker Compose.

## Algoritmos seleccionados

Se implementa un algoritmo por categoría, de acuerdo con el alcance del proyecto:

| Categoría | Algoritmo elegido | Propósito |
|---|---|---|
| Sincronización de relojes | Lamport y Berkeley | Orden lógico de eventos y sincronización de relojes |
| Exclusión mutua | Servidor centralizado | Serializar operaciones sobre el mismo producto y sucursal |
| Elección de coordinador | Bully | Elegir un nuevo coordinador cuando el actual falla |
| Consenso bizantino | OM(1) | Acordar un ajuste tolerando hasta un nodo traidor (N = 4 >= 3f + 1) |

Las variantes Ricart-Agrawala, Anillo de Token y elección por Anillo se
conservan como implementaciones de ensayo, pero no son los algoritmos
seleccionados para la entrega final.

## Componentes

| Carpeta | Responsabilidad |
|---|---|
| `nodo-coordinacion` | Cuatro procesos de coordinación N1–N4 con los algoritmos, puertos 8081–8084 |
| `ms-inventario` | Autoridad de escritura PostgreSQL, Outbox y fencing, puerto 8085 |
| `ms-catalogo` | Productos y sucursales con base de datos propia, puerto 8086 |
| `ms-ventas` | Registro persistente e idempotente del historial de ventas, puerto 8087 |
| `api-gateway` | Enrutamiento de catálogo, inventario, ventas y nodos, puerto 8088 |
| `frontend` | Panel React; REST a través del Gateway y Web STOMP, http://localhost:3000 |
| `pruebas` | Pruebas distribuidas y guion de demostración |
| `docs` | Contratos y documentos de fase |

RabbitMQ Management está disponible en `http://127.0.0.1:15672` para el entorno
local. El exchange de comunicación entre nodos es `inventario.nodos`.
El Gateway se publica en el puerto host 8088 para no interferir con servicios
locales que ya utilicen 8080.

## Compilar e iniciar

Ejecutar desde una terminal en la raíz del repositorio:

```bash
mvn -f nodo-coordinacion/pom.xml clean package
mvn -f ms-inventario/pom.xml clean package
mvn -f ms-catalogo/pom.xml clean package
mvn -f ms-ventas/pom.xml clean package
mvn -f api-gateway/pom.xml clean package
docker compose up -d --build
docker compose ps
```

Los Dockerfile copian los JAR generados por Maven. No usar
`docker compose down -v`: PostgreSQL y las réplicas guardan datos en volúmenes.

## Pruebas principales

Con el stack iniciado, ejecutar desde la raíz:

```bash
python3 pruebas/probar-lamport.py
python3 pruebas/probar-centralizado.py
python3 pruebas/probar-eleccion.py
python3 pruebas/probar-coordinador-caido.py
python3 pruebas/probar-om1.py
python3 pruebas/probar-catalogo.py
python3 pruebas/probar-ventas-servicio.py
python3 pruebas/probar-outbox-replicas.py
```

`pruebas/demo-final.sh` ejecuta la secuencia de la exposición.
Para detener los contenedores sin borrar datos: `docker compose down`.

## Equipo

- Alexander Sánchez: consenso OM(1) e integración
- María Chuico: sincronización de relojes y catálogo
- Mateo Rojas: elección de coordinador y panel
- Cristhian Valverde: exclusión mutua, inventario, Outbox y fencing
