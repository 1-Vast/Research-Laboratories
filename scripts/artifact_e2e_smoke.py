"""成果与私有对象存储 HTTP 冒烟：仅在一次性测试库和存储桶上运行。"""
import json
import os
import sys
import urllib.error
import urllib.request
import uuid

BASE = os.environ.get('LABFLOW_TEST_URL', 'http://127.0.0.1:8080/api/v1').rstrip('/')
PASSWORD = os.environ['LABFLOW_DEMO_PASSWORD']
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))
PDF = b'%PDF-1.7\nLabFlow smoke\n%%EOF\n'
checks = 0


def call(method, path, token=None, body=None, content_type='application/json'):
    if body is not None and content_type == 'application/json':
        body = json.dumps(body).encode()
    headers = {'Content-Type': content_type}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(BASE + path, data=body, headers=headers, method=method)
    try:
        response = OPENER.open(request)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        raw = response.read()
        if 'application/json' in response.headers.get('Content-Type', '') and raw:
            return response.status, json.loads(raw)
        return response.status, raw


def check(label, actual, expected):
    global checks
    if actual != expected:
        raise AssertionError(f'{label}: expected {expected!r}, got {actual!r}')
    checks += 1
    print('PASS', label)


def login(name):
    status, response = call('POST', '/auth/login', body={'username': name, 'password': PASSWORD})
    check(name + ' login', status, 200)
    return response['data']['accessToken']


def expect(method, path, token, body, expected):
    status, response = call(method, path, token, body)
    check(method + ' ' + path, status, expected)
    return response['data'] if response and isinstance(response, dict) else None


if '--verify-persistence' in sys.argv:
    with open(os.environ['LABFLOW_SMOKE_RECORD'], encoding='utf-8') as source:
        saved = json.load(source)
    member = login('researcher_a')
    status, contents = call('GET', f"/attachments/{saved['artifact_attachment']}/content", member)
    check('artifact download after restart', status, 200)
    check('artifact bytes after restart', contents, PDF)
    status, contents = call('GET', f"/tasks/{saved['task']}/attachments/{saved['task_attachment']}/content", member)
    check('task download after restart', status, 200)
    check('task bytes after restart', contents, PDF)
    print(f'{checks} persistence checks passed')
    sys.exit(0)


leader, pi, member, outsider = (login(name) for name in ('leader_demo', 'pi_demo', 'researcher_a', 'researcher_b'))
lab = expect('GET', '/labs', leader, None, 200)[0]['id']
member_id = expect('GET', '/me', member, None, 200)['id']
project = expect('POST', '/projects', leader, {'labId': lab, 'name': 'artifact-smoke-' + uuid.uuid4().hex[:10]}, 201)
pid = project['id']
expect('POST', f'/projects/{pid}/submit', leader, {'version': project['version']}, 200)
expect('POST', f'/projects/{pid}/approve', pi, {'decision': 'APPROVE', 'version': 1}, 200)
expect('POST', f'/projects/{pid}/members', leader, {'userId': member_id, 'memberType': 'MEMBER'}, 201)
material = {'title': 'HTTP smoke', 'type': 'EXPERIMENT_REPORT', 'description': 'temporary test'}
artifact = expect('POST', f'/projects/{pid}/artifacts', member, material, 201)
aid = artifact['id']
reserved = expect('POST', '/attachments', member, {'artifactId': aid, 'fileName': 'smoke.pdf', 'sizeBytes': len(PDF)}, 201)
attachment = reserved['id']
boundary = 'labflow-' + uuid.uuid4().hex
multipart = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="smoke.pdf"\r\n'
             'Content-Type: application/pdf\r\n\r\n').encode() + PDF + f'\r\n--{boundary}--\r\n'.encode()
status, response = call('PUT', f'/attachments/{attachment}/content', member, multipart, 'multipart/form-data; boundary=' + boundary)
check('upload to object store', status, 200)
check('attachment ready', response['data']['ready'], True)
status, contents = call('GET', f'/attachments/{attachment}/content', member)
check('authorized download', status, 200)
check('download bytes', contents, PDF)
check('cross-lab download rejected', call('GET', f'/attachments/{attachment}/content', outsider)[0], 403)
artifact = expect('GET', f'/artifacts/{aid}', member, None, 200)['artifact']
expect('POST', f'/artifacts/{aid}/submit', member, {'version': artifact['version']}, 200)
check('self review rejected', call('POST', f'/artifacts/{aid}/review', member, {'decision': 'APPROVE', 'version': artifact['version'] + 1})[0], 403)
expect('POST', f'/artifacts/{aid}/review', leader, {'decision': 'APPROVE', 'version': artifact['version'] + 1}, 200)
task = expect('POST', f'/projects/{pid}/tasks', leader,
              {'assigneeId': member_id, 'title': 'Attachment smoke'}, 201)
tid = task['id']
expect('POST', f'/tasks/{tid}/start', member, {'version': task['version']}, 200)
status, response = call('POST', f'/tasks/{tid}/attachments', member, multipart, 'multipart/form-data; boundary=' + boundary)
check('stage task attachment', status, 201)
task_attachment = response['data']['id']
expect('POST', f'/tasks/{tid}/submit', member, {'version': task['version'] + 1, 'attachmentIds': [task_attachment]}, 200)
history = expect('GET', f'/tasks/{tid}/submissions', member, None, 200)
check('attachment bound to snapshot', history[0]['attachments'][0]['id'], task_attachment)
status, contents = call('GET', f'/tasks/{tid}/attachments/{task_attachment}/content', member)
check('task attachment download', status, 200)
check('task attachment bytes', contents, PDF)
check('cross-lab task attachment rejected', call('GET', f'/tasks/{tid}/attachments/{task_attachment}/content', outsider)[0], 403)
expect('POST', f'/tasks/{tid}/review', leader, {'decision': 'APPROVE', 'version': task['version'] + 2}, 200)
if os.environ.get('LABFLOW_SMOKE_RECORD'):
    with open(os.environ['LABFLOW_SMOKE_RECORD'], 'w', encoding='utf-8') as target:
        json.dump({'artifact_attachment': attachment, 'task': tid, 'task_attachment': task_attachment}, target)
print(f'{checks} checks passed')
