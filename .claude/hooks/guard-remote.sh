#!/usr/bin/env bash
# PreToolUse hook for Bash: keeps Claude's GitHub access to this repository.
# - git push may only go to the `origin` remote, and origin must still point at this repo.
# - Remotes can't be added or changed (git remote add/set-url/rename, git config remote.*).
# - gh may not create, fork or change repositories (gh repo ..., gh api on repo-creating endpoints).
# Exit 2 blocks the command; the message on stderr is shown to Claude.

EXPECTED_REPO="umuieme/UMU-Video-Browser"

cmd=$(jq -r '.tool_input.command // empty')
[ -z "$cmd" ] && exit 0

deny() {
  echo "Blocked by .claude/hooks/guard-remote.sh: $1" >&2
  exit 2
}

# Check every command in a chain (;, &&, ||, |, newlines) on its own.
segments=$(printf '%s\n' "$cmd" | sed -E 's/(\&\&|\|\||;|\|)/\n/g')

while IFS= read -r seg; do
  # Tokens without quotes; good enough for the commands Claude runs here.
  read -r -a t <<< "$seg"
  n=${#t[@]}
  for ((i = 0; i < n; i++)); do
    tok=${t[i]##*/} # /usr/bin/git -> git

    if [ "$tok" = "gh" ]; then
      sub=${t[i+1]:-}
      case "$sub" in
        repo) deny "gh repo commands (create, fork, delete, rename, edit) are not allowed." ;;
        api)
          rest="${t[*]:i+2}"
          if printf '%s' "$rest" | grep -Eqi '(^|[ /])(user/repos|orgs/[^ ]+/repos|repos/[^ ]+/(forks|generate|transfer))([ ?]|$)'; then
            deny "gh api calls that create, fork or move repositories are not allowed."
          fi
          ;;
      esac
    fi

    if [ "$tok" = "git" ]; then
      # Skip git's global options (-C dir, -c key=val, --git-dir=...) to find the subcommand.
      j=$((i + 1))
      while [ $j -lt $n ]; do
        case "${t[j]}" in
          -C|-c|--git-dir|--work-tree|--namespace) j=$((j + 2)) ;;
          -*) j=$((j + 1)) ;;
          *) break ;;
        esac
      done
      sub=${t[j]:-}
      case "$sub" in
        remote)
          case "${t[j+1]:-}" in
            add|set-url|rename|remove|rm|set-head|set-branches)
              deny "changing git remotes is not allowed." ;;
          esac
          ;;
        config)
          if printf '%s' "${t[*]:j+1}" | grep -Eqi '(^| )(remote\.|url\.|branch\.[^ ]*\.(remote|pushremote)|remote\.pushdefault)'; then
            deny "changing remote, URL rewrite or push-remote settings with git config is not allowed."
          fi
          ;;
        push)
          remote=""
          k=$((j + 1))
          while [ $k -lt $n ]; do
            a=${t[k]}
            case "$a" in
              --repo=*) remote=${a#--repo=}; break ;;
              --repo) remote=${t[k+1]:-}; break ;;
              --receive-pack|--exec|-o|--push-option) k=$((k + 2)) ;;
              -*) k=$((k + 1)) ;;
              *) remote=$a; break ;;
            esac
          done
          if [ -n "$remote" ] && [ "$remote" != "origin" ]; then
            deny "git push may only target the 'origin' remote (got '$remote')."
          fi
          if [ -z "$remote" ]; then
            others=$(git remote 2>/dev/null | grep -vx origin)
            [ -n "$others" ] && deny "this repo has remotes other than origin; name 'origin' explicitly in git push."
          fi
          url=$(git remote get-url --push origin 2>/dev/null)
          case "$url" in
            *"github.com:$EXPECTED_REPO.git"|*"github.com/$EXPECTED_REPO.git"|*"github.com:$EXPECTED_REPO"|*"github.com/$EXPECTED_REPO") ;;
            *) deny "origin's push URL ($url) is not $EXPECTED_REPO." ;;
          esac
          ;;
      esac
    fi
  done
done <<< "$segments"

exit 0
