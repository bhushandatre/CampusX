#!/usr/bin/env bash
# Creates load-test users load1..loadN@campus.edu (password "password123") and marks them verified.
# Run against the local Docker Compose stack only: it writes straight to the MySQL container.
set -euo pipefail
N="${1:-50}"
BASE="${BASE_URL:-http://localhost:8080}"

for i in $(seq 1 "$N"); do
  curl -s -o /dev/null -X POST "$BASE/api/v1/auth/register" \
    -H 'Content-Type: application/json' \
    -d "{\"email\":\"load$i@campus.edu\",\"password\":\"password123\",\"name\":\"Load User $i\"}" || true
done

docker compose exec -T mysql sh -c \
  'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" -e "UPDATE users SET email_verified = 1 WHERE email LIKE '"'"'load%@campus.edu'"'"'"' 2>/dev/null

echo "Seeded $N load-test users"
