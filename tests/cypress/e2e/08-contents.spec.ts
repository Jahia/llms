import {addMixins, addNode, addVanityUrl, createUser, deleteNode, deleteSite, deleteUser, grantRoles, publishAndWaitJobEnding} from '@jahia/cypress';
import {createSiteWithPages} from '../support/fixtures';
import {errorOf, fetchFile, GENERATE, gql, ROOT, User} from '../support/llms';

const RULES = `query ($siteKey: String!) {
    llms { rules(siteKey: $siteKey) { includedTypes maxMainResources maxDepth } }
}`;

// What the content editor shows for a node: its sections and the groups of fields in each.
const EDIT_FORM = `query ($path: String!) {
    forms { editForm(uuidOrPath: $path, uiLocale: "en", locale: "en") { sections { name fieldSets { name visible } } } }
}`;

/** An ordinary editor: every assertion on what the editor shows is made with this account, not with root. */
const EDITOR: User = {name: 'llms-editor', password: 'Llms-editor-1'};
/** A role that carries the permission of the module and nothing else. */
const LISTER_ROLE = 'llms-lister';

/**
 * Two things a site may need beyond its page tree: the contents that are shown as a page of their own
 * (a news item, an article: jmix:mainResource), and a configuration of its own, among which listing only
 * the pages an editor marked.
 */
describe('contents shown as a page, and the configuration of one site', () => {
    const SITE = 'llmsContents';
    const OTHER = 'llmsContentsOther';
    const ABOUT = `/sites/${SITE}/home/about`;
    const NEWS = `/sites/${SITE}/contents/launch`;

    const generated = (full: boolean, siteKey = SITE) =>
        gql(ROOT(), GENERATE, {siteKey, language: 'en', baseUrl: 'https://www.example.com', full}).then(response => {
            expect(errorOf(response)).to.eq(null);
            return response.body.data.llms.generate.content as string;
        });

    /** Writes the configuration of the site, as an operator does with a .cfg file, and waits for it to apply. */
    const configureSite = (properties: Record<string, string>) => {
        cy.request({
            method: 'POST',
            url: '/modules/api/provisioning',
            auth: {user: 'root', pass: Cypress.env('SUPER_USER_PASSWORD')},
            headers: {'Content-Type': 'application/json'},
            body: [{
                editConfiguration: 'org.jahia.modules.llms.site',
                configIdentifier: SITE,
                properties: {siteKey: SITE, maxMainResources: '', includedNodeTypes: '', maxDepth: '', linkToMarkdown: '', ...properties}
            }]
        }).its('status').should('eq', 200);
        cy.request({url: '/cms/logout', failOnStatusCode: false});
        // The configuration reaches the module a moment after the call returns.
        cy.wait(2000);
    };

    const news = (name: string, title: string, body: string) => addNode({
        parentPathOrId: `/sites/${SITE}/contents`,
        primaryNodeType: 'jnt:news',
        name,
        properties: [
            {name: 'jcr:title', value: title, language: 'en'},
            {name: 'desc', value: `<p>${body}</p>`, language: 'en'}
        ]
    });

    before(() => {
        createSiteWithPages(SITE);
        createSiteWithPages(OTHER);
        news('launch', 'Product launch', 'The launch went well.');
        publishAndWaitJobEnding(`/sites/${SITE}/contents`, ['en']);
        // Never published: no visitor reads it, so no file names it.
        news('embargo', 'Embargoed news', 'Not for visitors yet.');
    });

    after(() => {
        configureSite({});
        deleteUser(EDITOR!.name);
        deleteNode(`/roles/${LISTER_ROLE}`);
        deleteSite(SITE);
        deleteSite(OTHER);
    });

    /** Whether the content editor offers the option List in llms.txt on a page, to that user. */
    const optionShownTo = (user: User, path: string) => gql(user, EDIT_FORM, {path}).then(response => {
        expect(errorOf(response)).to.eq(null);
        const sections = response.body.data.forms.editForm.sections as {fieldSets: {name: string, visible: boolean}[]}[];
        // Jahia 8.2.4 returns a field set its user may not use with visible false, where older releases leave
        // it out: the content editor shows only the visible ones.
        return sections.some(section => section.fieldSets.some(fieldSet => fieldSet.name === 'jmix:llmsListed' && fieldSet.visible));
    });

    it('offers the option List in llms.txt only to who holds its permission on the site', () => {
        deleteUser(EDITOR!.name);
        createUser(EDITOR!.name, EDITOR!.password);
        grantRoles(`/sites/${SITE}`, ['editor'], EDITOR!.name, 'USER');
        grantRoles(`/sites/${OTHER}`, ['editor'], EDITOR!.name, 'USER');
        // An editor of the site, without the permission: the option would do nothing, and is not shown.
        optionShownTo(EDITOR, ABOUT).should('eq', false);

        addNode({
            parentPathOrId: '/roles',
            name: LISTER_ROLE,
            primaryNodeType: 'jnt:role',
            properties: [
                {name: 'j:permissionNames', values: ['llmsListPages']},
                {name: 'j:roleGroup', value: 'edit-role'},
                {name: 'j:privilegedAccess', value: 'true'}
            ]
        });
        grantRoles(`/sites/${SITE}`, [LISTER_ROLE], EDITOR!.name, 'USER');
        optionShownTo(EDITOR, ABOUT).should('eq', true);
        // The permission is held on one site: the same editor is not offered the option on the other.
        optionShownTo(EDITOR, `/sites/${OTHER}/home/about`).should('eq', false);
    });

    it('lists a published content shown as a page after the pages, under the folder that holds it', () => {
        generated(false).then(content => {
            // The address is the one Jahia gives the content: here the vanity URL a news item gets.
            expect(content).to.match(/\n## Contents\n\n- \[Product launch\]\(https:\/\/www\.example\.com\/[^)\s]*launch[^)\s]*\)/);
            expect(content.indexOf('[About us]'), 'pages come first').to.be.lessThan(content.indexOf('[Product launch]'));
            expect(content).to.not.contain('Embargoed news');
        });
    });

    it('writes that content in llms-full.txt, and leaves the unpublished one out', () => {
        generated(true).then(content => {
            expect(content).to.contain('# Product launch').and.to.contain('The launch went well.');
            expect(content).to.not.contain('Not for visitors yet.');
        });
    });

    it('serves that content as Markdown and names its Markdown version in its head', () => {
        fetchFile(`${NEWS}.html.md`).then(response => {
            expect(response.status).to.eq(200);
            expect(response.body).to.contain('The launch went well.');
        });
        fetchFile(`${NEWS}.html`).then(response => {
            expect(response.status).to.eq(200);
            expect(response.body).to.match(/<link rel="alternate" type="text\/markdown" href="[^"]*launch\.html\.md"/);
        });
    });

    /**
     * A content is often known by a vanity URL, which has no .html: its Markdown version is at that
     * vanity URL followed by .md, on the host of its site, as the page itself is.
     */
    it('serves the Markdown version of a content at its vanity URL followed by .md', () => {
        const host = {Host: `${SITE}.test`.toLowerCase()};
        fetchFile('/news/product-launch', host).its('status').should('eq', 200);
        fetchFile('/news/product-launch.md', host).then(response => {
            expect(response.status).to.eq(200);
            expect(response.headers['content-type']).to.match(/^text\/markdown;\s*charset=utf-8$/i);
            expect(response.body).to.contain('The launch went well.');
            // The vanity URL is the reference, not the address of the node.
            expect(response.headers.link).to.contain('/news/product-launch>; rel="canonical"');
        });
        // Not a vanity URL: nothing is served.
        fetchFile('/news/no-such-news.md', host).its('status').should('eq', 404);
        // The news that was never published has a vanity URL in the editing workspace only.
        fetchFile('/news/embargoed-news.md', host).its('status').should('eq', 404);
        // On a host that is no site's, Jahia still answers the vanity URL: so does its Markdown version.
        fetchFile('/news/product-launch.md', {Host: 'shared-host.test'}).then(response => {
            expect(response.status).to.eq(200);
            expect(response.body).to.contain('The launch went well.');
        });
    });

    it('does not choose between two sites that use the same vanity URL when the host does not say which', () => {
        [SITE, OTHER].forEach(site => {
            addVanityUrl(`/sites/${site}/home/about`, 'en', '/about-us');
            publishAndWaitJobEnding(`/sites/${site}/home/about`, ['en']);
        });
        // The host of a site names the site: its own page is served.
        fetchFile('/about-us.md', {Host: `${SITE}.test`.toLowerCase()}).its('status').should('eq', 200);
        fetchFile('/about-us.md', {Host: `${OTHER}.test`.toLowerCase()}).its('status').should('eq', 200);
        // A host that is no site's does not: two pages answer to that address, none is picked.
        fetchFile('/about-us.md', {Host: 'shared-host.test'}).its('status').should('eq', 404);
    });

    it('links llms.txt to the Markdown versions, vanity URLs included, when the site is configured so', () => {
        configureSite({linkToMarkdown: 'true'});
        generated(false).then(content => {
            // A page is linked by its address followed by .md, or by its vanity URL followed by .md.
            expect(content).to.match(/\[Home\]\(https:\/\/www\.example\.com\/[^)\s]*home\.html\.md\)/);
            expect(content).to.match(/\[About us\]\(https:\/\/www\.example\.com\/[^)\s]+\.md\)/);
            expect(content).to.match(/\[Product launch\]\(https:\/\/www\.example\.com\/news\/product-launch\.md\)/);
        });
        configureSite({});
        generated(false).should('contain', '/news/product-launch)').and('not.contain', '.md)');
    });

    it('lets one site list no such content, without changing the other sites', () => {
        configureSite({maxMainResources: '0', maxDepth: '7'});
        generated(false).should('not.contain', 'Product launch').and('contain', '[About us]');
        gql(ROOT(), RULES, {siteKey: SITE}).then(response => {
            expect(response.body.data.llms.rules).to.deep.eq({includedTypes: [], maxMainResources: 0, maxDepth: 7});
        });
        gql(ROOT(), RULES, {siteKey: OTHER}).then(response => {
            expect(response.body.data.llms.rules).to.deep.eq({includedTypes: [], maxMainResources: 100, maxDepth: 10});
        });
    });

    it('lists only the pages and contents an editor marked, when the site is configured so', () => {
        configureSite({includedNodeTypes: 'jmix:llmsListed'});
        gql(ROOT(), RULES, {siteKey: SITE}).then(response => {
            expect(response.body.data.llms.rules.includedTypes).to.deep.eq(['jmix:llmsListed']);
        });
        // Nothing is marked yet.
        generated(false).should('not.contain', '[About us]').and('not.contain', '[Product launch]');

        addMixins(ABOUT, ['jmix:llmsListed']);
        addMixins(NEWS, ['jmix:llmsListed']);
        // Marked in the editing workspace only: the files follow what is published.
        generated(false).should('not.contain', '[About us]');
        publishAndWaitJobEnding(ABOUT, ['en']);
        publishAndWaitJobEnding(NEWS, ['en']);
        generated(false).then(content => {
            expect(content).to.contain('[About us]').and.to.contain('[Product launch]');
            // The home page is not marked.
            expect(content).to.not.match(/\]\(https:\/\/www\.example\.com\/(sites\/llmsContents\/)?home\.html\)/);
        });
        // The other site lists every page, as before.
        generated(false, OTHER).should('contain', '[About us]');

        // A marked content is listed however many more recent ones are not marked: with room for one
        // content only, the unmarked news published after it does not take its place.
        news('later', 'Later news', 'Published after the launch.');
        publishAndWaitJobEnding(`/sites/${SITE}/contents/later`, ['en']);
        configureSite({includedNodeTypes: 'jmix:llmsListed', maxMainResources: '1'});
        generated(false).should('contain', '[Product launch]').and('not.contain', '[Later news]');
    });

    /**
     * A content often keeps the name of the file or the title it came from: a space or an accent, which
     * its address carries encoded. Its Markdown version is at that same address, encoded the same way.
     */
    it('serves the Markdown version of a content whose name has a space or an accent', () => {
        news('tomcat config', 'Tomcat configuration', 'Set the connector encoding.');
        news('café', 'Coffee', 'Served in the morning.');
        publishAndWaitJobEnding(`/sites/${SITE}/contents/tomcat config`, ['en']);
        publishAndWaitJobEnding(`/sites/${SITE}/contents/café`, ['en']);
        const host = {Host: `${SITE}.test`.toLowerCase()};
        [`/sites/${SITE}/contents/tomcat%20config.html.md`, `/sites/${SITE}/contents/tomcat%20config.md`].forEach(address => {
            fetchFile(address).then(response => {
                expect(response.status, address).to.eq(200);
                expect(response.body).to.contain('Set the connector encoding.');
            });
        });
        // On the host of the site, where the address has no /sites/<key>.
        fetchFile('/contents/tomcat%20config.html.md', host).then(response => {
            expect(response.status).to.eq(200);
            expect(response.headers.link).to.contain('/contents/tomcat%20config.html>; rel="canonical"');
        });
        fetchFile(`/sites/${SITE}/contents/caf%C3%A9.html.md`).then(response => {
            expect(response.status).to.eq(200);
            expect(response.body).to.contain('Served in the morning.');
        });
        // A plus sign is a plus sign, not a space: no content has that name.
        fetchFile(`/sites/${SITE}/contents/tomcat+config.html.md`).its('status').should('eq', 404);
    });
});
