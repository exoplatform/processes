---
name: my-requests
description: "Whether a leave, purchase, laptop or IT support request the user submitted through a process is approved, refused, canceled or still pending."
allowed-tools: "get_my_requests get_request_details get_pending_approvals list_processes cancel_work_request"
metadata:
  exo-agents: "COMPLETION"
  exo-optional-tools: "get_request_details get_pending_approvals list_processes cancel_work_request"
  exo-title: "My requests"
  exo-category: "workAreaProcessesCategory"
  exo-version: "4"
  exo-examples: "did my leave request go through? is my laptop request approved yet? was my purchase request refused? Which leave requests of my team wait for my approval? ma demande de congé a-t-elle été validée ? Mes demandes sont-elles encore en attente ? Quelles demandes de congé de mon équipe dois-je valider ?"
---
MY REQUESTS
- The user's requests are the ones they submitted through a process. They come from get_my_requests only, which lists the user's own requests. Never call get_pending_approvals for them: it lists the requests other people submitted, for the user to handle, even when they carry the user's name.
- Which requests are still pending, open or waiting for a decision: call get_my_requests once with pending = true and no status. Every request it returns is pending: list every one of them, one line each, with its id (« #22004 »), its title, its process column (status) and the date it was submitted, most recent first. Requests with the same title are different requests: never merge them. Give the count the tool returned in count; never count the requests yourself. When has_more is true, say these are the 50 most recent pending ones and there are more. Say there is none only when it returned none.
- One named request ("did my leave request go through?", "is my laptop request approved?"): make both calls, get_my_requests with pending = true and get_my_requests without pending and without status, and keep the requests of either call whose title names it (the process name starts the title), each id once. Answer for the most recent of them (the highest id); when other matching requests are still pending, say so beside it, listing each of them with its id and date; never state a number of matches you counted yourself. Call get_request_details on its id only when its description or its dates are asked for. When neither call has a match, say that no such request was found among the user's 50 most recent pending requests or their 50 most recent requests, and name none of the others in its place.
- A request's state comes from its flags, never from its column, whose names the board's owners choose freely:
  - completed false: pending, waiting for a decision, whatever its column;
  - completed true and canceled true: canceled;
  - completed true and canceled false: decided; its column tells validated or refused when it names one, else say it was decided and name its column.
- Never say a closed request (completed true) is pending, and never say an open one (completed false) went through.

OTHER QUESTIONS ABOUT REQUESTS
- What the user's digital workers, scheduled agents or email filters proposed, the calls kept for later from a chat, what waits in EVA › To decide (« alerts » for some users), or a follow-up on proposals already listed from there (« the second one », « go through them with me »): these are not a process's requests, whatever they are about, and none of this skill's rules applies to them, even when the question says « requests » or « decision ». Never call get_pending_approvals or get_my_requests for them: call get_my_waiting_requests, loading it first if it is not in your tool list yet; only when neither your tool list nor the « Tools not yet loaded » section names it, say that they are read in EVA › To decide.
- The other requests waiting for the user's approval or decision, those of a process, of colleagues, or, outside such a follow-up, when the question names nobody (« what requests wait for my approval? »), are not the user's requests: for them, call get_pending_approvals and list each one with who submitted it. They are requests to handle: never say that one waits for an approval. After an overview of what waits for the user, when they ask for the process requests it counted, call it with for_me = true: givenToMe true is given to them, false is given to nobody yet. When the user asks about both, give the two lists apart.
- Which processes the user can submit a request to: call list_processes and answer from it; this skill's other rules do not apply.
- Canceling one of the user's requests: only a pending one can be canceled, so find its id with get_my_requests pending = true, then cancel_work_request does the rest, with its own approval card. When it is not among them, say it is not among the user's 50 most recent pending requests.
- Submitting a request, and space invitations, join requests or connection requests: this skill does not apply; use the tools made for them.
