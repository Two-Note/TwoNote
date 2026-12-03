{
  pkgs ? let
    lock = builtins.fromJSON (builtins.readFile ../devenv.lock);
    nixpkgs = lock.nodes.nixpkgs.locked;
  in
  import (builtins.fetchTarball {
    url = "https://github.com/${nixpkgs.owner}/${nixpkgs.repo}/archive/${nixpkgs.rev}.tar.gz";
    sha256 = nixpkgs.narHash;
  }) { },
  distPath ? ./.,
  tag ? "latest",
}:

let
  serverJre = pkgs.jre21_minimal.override {
    jdk = pkgs.jdk21_headless;
    modules = [
      "java.base"
      "java.compiler"
      "java.desktop"
      "java.instrument"
      "java.management"
      "java.naming"
      "java.net.http"
      "java.security.jgss"
      "java.sql"
      "java.xml"
      "jdk.crypto.ec"
      "jdk.httpserver"
      "jdk.jfr"
      "jdk.unsupported"
    ];
  };

  serverApp = pkgs.runCommand "twonote-server-app" { } ''
    mkdir -p $out/app/lib
    cp -r ${distPath}/lib/* $out/app/lib/
  '';

  frontendStatic = pkgs.runCommand "twonote-frontend-static" { } ''
    mkdir -p $out/usr/share/nginx/html
    cp -r ${distPath}/* $out/usr/share/nginx/html/
    find $out/usr/share/nginx/html -name '*.map' -delete
  '';

  nginxConf = pkgs.writeTextDir "etc/nginx/nginx.conf" ''
    user nobody nobody;
    worker_processes auto;
    pid /tmp/nginx.pid;
    error_log /dev/stderr warn;

    events {
      worker_connections 1024;
    }

    http {
      include ${pkgs.nginx}/conf/mime.types;
      default_type application/octet-stream;

      access_log /dev/stdout;
      sendfile on;
      keepalive_timeout 65;

      client_body_temp_path /tmp/nginx_client_body;
      proxy_temp_path       /tmp/nginx_proxy;
      fastcgi_temp_path     /tmp/nginx_fastcgi;
      uwsgi_temp_path       /tmp/nginx_uwsgi;
      scgi_temp_path        /tmp/nginx_scgi;

      include ${../docker/nginx/nginx_prod.conf};
    }
  '';

  tmpDir = pkgs.runCommand "tmp-dir" { } ''
    mkdir -p $out/tmp
    chmod 1777 $out/tmp
  '';
in
{
  server = pkgs.dockerTools.buildLayeredImage {
    name = "codeberg.org/twonote/twonote/server";
    inherit tag;

    contents = [
      serverJre
      pkgs.cacert
      pkgs.tzdata
      serverApp
      tmpDir
    ];

    config = {
      WorkingDir = "/app";
      Entrypoint = [
        "${serverJre}/bin/java"
        "--enable-native-access=ALL-UNNAMED"
        "-cp"
        "/app/lib/*"
        "org.twonote.ApplicationKt"
      ];
      ExposedPorts = {
        "8081/tcp" = { };
      };
      Env = [
        "JAVA_HOME=${serverJre}"
        "SSL_CERT_FILE=${pkgs.cacert}/etc/ssl/certs/ca-bundle.crt"
      ];
    };
  };

  frontend = pkgs.dockerTools.buildLayeredImage {
    name = "codeberg.org/twonote/twonote/frontend";
    inherit tag;

    contents = [
      pkgs.nginx
      pkgs.fakeNss
      frontendStatic
      nginxConf
      tmpDir
    ];

    config = {
      Entrypoint = [
        "${pkgs.nginx}/bin/nginx"
        "-e"
        "stderr"
        "-c"
        "/etc/nginx/nginx.conf"
        "-g"
        "daemon off;"
      ];
      ExposedPorts = {
        "80/tcp" = { };
      };
    };
  };
}
