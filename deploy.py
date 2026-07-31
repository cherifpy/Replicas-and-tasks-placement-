from enoslib.api import *
from enoslib.infra.enos_g5k.provider import G5k
from enoslib.infra.enos_g5k.configuration import (
    G5kConf,
    NetworkConf
)

# ----------------------------
# Configuration Grid'5000
# ----------------------------
conf = G5kConf.from_settings(
    job_name="Runing simulation",
    walltime="01:00:00"
)

conf.add_machine(
    roles=["java_nodes"],
    cluster="ecotype",     # cluster à Nantes (modifiable)
    nodes=2,
    primary_network=NetworkConf(type="prod")
)

# ----------------------------
# Provider
# ----------------------------
provider = G5k(conf)

# ----------------------------
# Réservation des noeuds
# ----------------------------
roles, networks = provider.init()

java_nodes = roles["java_nodes"]

# ----------------------------
# Installation Java 25
# ----------------------------
with play_on(
        roles=java_nodes,
        become=True
) as p:

    # Dépendances
    p.shell("apt update")

    # Téléchargement Java 25 (Oracle .deb)
    p.shell("""
        wget -q https://download.oracle.com/java/25/latest/jdk-25_linux-x64_bin.deb
        dpkg -i jdk-25_linux-x64_bin.deb || apt -f install -y
    """)

    # Vérification
    p.shell("java -version")
    p.shell("javac -version")

# ----------------------------
# Lancer starter.py
# ----------------------------
with play_on(roles=java_nodes) as p:

    # Copier les fichiers
    p.copy(src="starter.py", dest="/tmp/starter.py")
    p.copy(src="Main.java", dest="/tmp/Main.java")

    # Exécution
    p.shell("python3 /tmp/starter.py")