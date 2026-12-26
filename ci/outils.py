"""Installe des outils dans .outils/ (rien n'est installé sur la machine Jenkins).
Usage : python3 ci/outils.py jdk maven node arduino
Passe par le proxy si https_proxy est défini. Vérifie la somme de contrôle de chaque archive."""
import hashlib, os, shutil, sys, tarfile, urllib.parse, urllib.request

OUTILS = {
    "jdk": ("https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_linux_hotspot_21.0.13.1_2.tar.gz",
            "sha256", "bb8a93f9ae6e7a693b2b721e85dbeff26ae1a77447985a8d7afcdd9c7cf6222e"),
    "maven": ("https://archive.apache.org/dist/maven/maven-3/3.9.16/binaries/apache-maven-3.9.16-bin.tar.gz",
              "sha512", "831a8591fe20c8243b1dbe7d71e3244f31d1665b0804b2e825e38cbbe5ce0cafb8338851f90780735568773e0a6cd07bbec107cda0b896b008b861075358b6f6"),
    "node": ("https://nodejs.org/dist/v22.24.0/node-v22.24.0-linux-x64.tar.gz",
             "sha256", "041b90ba23e6cdf953295aa9eb437e4eba1e161eb492d52b63c1860ae428a463"),
    "arduino": ("https://github.com/arduino/arduino-cli/releases/download/v1.6.1/arduino-cli_1.6.1_Linux_64bit.tar.gz",
                "sha256", "dfc19ec8da960ac5ab8b527a8964ce1ba9252b29bf025971c496efc3294f24c4"),
}


def installer(nom):
    url, algo, attendu = OUTILS[nom]
    dossier = os.path.join(".outils", nom)
    marque = os.path.join(dossier, ".somme")
    if os.path.exists(marque) and open(marque).read() == attendu:
        print(nom, ": déjà installé")
        return
    shutil.rmtree(dossier, ignore_errors=True)
    os.makedirs(".outils", exist_ok=True)
    archive = dossier + ".tar.gz"
    urllib.request.urlretrieve(url, archive)
    h = hashlib.new(algo)
    with open(archive, "rb") as f:
        for bloc in iter(lambda: f.read(1 << 20), b""):
            h.update(bloc)
    if h.hexdigest() != attendu:
        sys.exit(f"{nom} : somme de contrôle incorrecte")
    tmp = dossier + ".tmp"
    shutil.rmtree(tmp, ignore_errors=True)
    with tarfile.open(archive) as t:
        t.extractall(tmp, filter="data")
    contenu = os.listdir(tmp)
    # la plupart des archives contiennent un seul dossier racine
    seul = len(contenu) == 1 and os.path.isdir(os.path.join(tmp, contenu[0]))
    os.rename(os.path.join(tmp, contenu[0]) if seul else tmp, dossier)
    shutil.rmtree(tmp, ignore_errors=True)
    os.remove(archive)
    open(marque, "w").write(attendu)
    print(nom, ": installé")


def reglages_maven():
    """Maven n'utilise pas https_proxy : il lui faut un settings.xml."""
    proxy = os.environ.get("https_proxy")
    bloc = ""
    if proxy:
        u = urllib.parse.urlparse(proxy)
        bloc = "<proxies>" + "".join(
            f"<proxy><id>{p}</id><active>true</active><protocol>{p}</protocol><host>{u.hostname}</host>"
            f"<port>{u.port}</port><nonProxyHosts>localhost|127.0.0.1</nonProxyHosts></proxy>"
            for p in ("http", "https")) + "</proxies>"
    open(".outils/settings.xml", "w").write(f"<settings>{bloc}</settings>\n")


for n in sys.argv[1:]:
    installer(n)
    if n == "maven":
        reglages_maven()
