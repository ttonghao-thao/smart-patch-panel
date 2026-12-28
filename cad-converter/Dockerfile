FROM node:22-bookworm-slim AS campus-reader
WORKDIR /dwg
COPY dwg/package*.json ./
RUN npm ci --ignore-scripts --no-fund --no-audit
COPY dwg/read.mjs .

FROM python:3.12-slim-bookworm AS libredwg
ARG LIBREDWG_VERSION=0.13.4
ARG LIBREDWG_SHA256=7e153ea4dac4cbf3dc9c50b9ef7a5604e09cdd4c5520bcf8017877bbe1422cd5
RUN apt-get update && apt-get install -y --no-install-recommends build-essential pkg-config curl xz-utils ca-certificates \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
RUN curl --fail --location --retry 3 "https://ftp.gnu.org/gnu/libredwg/libredwg-${LIBREDWG_VERSION}.tar.xz" -o /src/libredwg.tar.xz \
    && echo "${LIBREDWG_SHA256}  /src/libredwg.tar.xz" | sha256sum -c - \
    && tar -xJf libredwg.tar.xz --strip-components=1 \
    && ./configure --disable-shared --disable-bindings --disable-docs \
    && make -j2 \
    && install -D programs/dwglayers /stage/bin/dwglayers \
    && install -D programs/dwg2dxf /stage/bin/dwg2dxf \
    && install -D COPYING /stage/share/libredwg/COPYING \
    && install -D /src/libredwg.tar.xz /stage/share/libredwg/source.tar.xz

FROM python:3.12-slim-bookworm
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 \
    OMP_NUM_THREADS=2 OPENBLAS_NUM_THREADS=1 MKL_NUM_THREADS=1 NUMEXPR_NUM_THREADS=1
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends libstdc++6 libatomic1 fontconfig fonts-dejavu-core fonts-wqy-zenhei libglib2.0-0 \
    && rm -rf /var/lib/apt/lists/*
COPY --from=libredwg /stage/ /usr/local/
COPY requirements.lock .
ARG PIP_INDEX_URL=https://pypi.org/simple
RUN pip install --no-cache-dir --require-hashes --only-binary=:all: -r requirements.lock
COPY --from=campus-reader /usr/local/bin/node /usr/local/bin/node
COPY --from=campus-reader /dwg /app/dwg
RUN node -e "import('./dwg/node_modules/@mlightcad/libredwg-web/dist/libredwg-web.js').then(m=>m.LibreDwg.create('/app/dwg/node_modules/@mlightcad/libredwg-web/wasm/'))"
COPY app.py .
COPY cad_engine cad_engine
EXPOSE 8090
CMD ["python", "app.py"]
