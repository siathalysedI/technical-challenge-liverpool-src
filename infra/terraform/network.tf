# Egreso estable del backend: sin esto Cloud Run sale por el pool dinámico
# regional de Google y Atlas no puede allowlistearlo sin abrir 0.0.0.0/0.
# La cadena es red propia -> subred -> Cloud NAT con una IP externa reservada;
# el servicio backend enruta ALL_TRAFFIC por aquí (vpc_access en cloud-run.tf).

resource "google_compute_network" "pedidos_egress" {
  name                    = "pedidos-egress-vpc"
  auto_create_subnetworks = false
}

resource "google_compute_subnetwork" "pedidos_egress" {
  name                     = "pedidos-egress-us-central1"
  network                  = google_compute_network.pedidos_egress.id
  region                   = var.region
  ip_cidr_range            = "10.20.0.0/26"
  private_ip_google_access = true
}

resource "google_compute_router" "pedidos_nat" {
  name    = "pedidos-nat-router"
  network = google_compute_network.pedidos_egress.id
  region  = var.region
}

# La /32 que se pega en Atlas Network Access.
resource "google_compute_address" "pedidos_nat" {
  name         = "pedidos-nat-ip"
  region       = var.region
  address_type = "EXTERNAL"
}

resource "google_compute_router_nat" "pedidos_nat" {
  name                               = "pedidos-nat"
  router                             = google_compute_router.pedidos_nat.name
  region                             = var.region
  nat_ip_allocate_option             = "MANUAL_ONLY"
  nat_ips                            = [google_compute_address.pedidos_nat.self_link]
  source_subnetwork_ip_ranges_to_nat = "LIST_OF_SUBNETWORKS"

  subnetwork {
    name                    = google_compute_subnetwork.pedidos_egress.id
    source_ip_ranges_to_nat = ["ALL_IP_RANGES"]
  }

  # Sin logs de traducción el NAT falla en silencio; solo errores para no
  # inundar Logging con cada conexión a Atlas.
  log_config {
    enable = true
    filter = "ERRORS_ONLY"
  }
}
