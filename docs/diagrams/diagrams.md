```mermaid
sequenceDiagram
    participant C as Client
    participant O as Order Service
    participant P as Product Service
    participant I as Inventory Service
    participant DB as Order Database

    C->>O: Create order
    O->>P: Get product and price
    P-->>O: Product details
    O->>I: Reserve stock
    I-->>O: Reservation successful
    O->>DB: Save order
    DB-->>O: Order created
    O-->>C: Order confirmation
```
